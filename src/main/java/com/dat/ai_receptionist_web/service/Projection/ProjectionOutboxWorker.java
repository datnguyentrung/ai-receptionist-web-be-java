package com.dat.ai_receptionist_web.service.Projection;

import io.micrometer.core.instrument.MeterRegistry;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.dat.ai_receptionist_web.enums.Infrastructure.ProjectionType;
import java.util.UUID;
import com.dat.ai_receptionist_web.service.Core.TenantJobRunner;
import java.time.Duration;
import java.util.List;

@Component
@RequiredArgsConstructor
@Slf4j
public class ProjectionOutboxWorker {
    private final ProjectionOutboxService outboxService;
    private final ProjectionDispatcher dispatcher;
    private final ProjectionRetryPolicy retryPolicy;
    private final MeterRegistry meterRegistry;
    private final TenantJobRunner tenantJobRunner;

    @Value("${projection.worker.batch-size:20}")
    private int batchSize;

    @Value("${app.announcement.command-max-attempts:5}")
    private int notificationMaxAttempts = 5;

    @Value("${projection.worker.lease-seconds:60}")
    private int leaseSeconds = 60;

    @Value("${projection.worker.idle-poll-delay-ms:60000}")
    private long idlePollDelayMs = 60000;

    private final java.util.concurrent.ConcurrentMap<UUID, Long> nextIdlePoll = new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * Tác dụng: Thực hiện logic poll của lớp hiện tại.
     * Input: Không có tham số đầu vào.
     * Output: Không trả về dữ liệu; cập nhật trạng thái hoặc ném lỗi khi xử lý thất bại.
     */
    @Scheduled(fixedDelayString = "${projection.worker.poll-delay-ms:5000}",
            initialDelayString = "${projection.worker.poll-delay-ms:5000}")
    public void poll() {
        tenantJobRunner.runForAllActiveTenants("projection-outbox", tenantId -> {
            if (System.currentTimeMillis() < nextIdlePoll.getOrDefault(tenantId, 0L)) return;
            if (processSignaledBatch(tenantId) == 0) {
                nextIdlePoll.put(tenantId, System.currentTimeMillis() + idlePollDelayMs);
            }
        });
    }

    public int processSignaledBatch(UUID tenantId) {
        String claimToken = UUID.randomUUID().toString();
        List<ProjectionJob> jobs = outboxService.claimReadyJobs(batchSize, claimToken, tenantId, leaseSeconds);
        jobs.forEach(job -> processOne(job, claimToken));
        if (!jobs.isEmpty()) nextIdlePoll.remove(tenantId);
        return jobs.size();
    }

    /**
     * Tác dụng: Xử lý một đơn vị công việc theo logic nghiệp vụ của lớp.
     * Input: Nhận ProjectionJob job từ caller hoặc request.
     * Output: Không trả về dữ liệu; cập nhật trạng thái hoặc ném lỗi khi xử lý thất bại.
     */
    private void processOne(ProjectionJob job, String claimToken) {
        long startedAt = System.nanoTime();
        try {
            log.info("PROJECTION_JOB_STARTED id={} type={} key={} revision={} retryCount={}",
                    job.id(), job.projectionType(), job.projectionKey(), job.revision(), job.retryCount());
            dispatcher.process(job);
            boolean acked = outboxService.ack(job.id(), job.revision(), claimToken);
            boolean released = !acked && outboxService.releaseSuperseded(job.id(), job.revision(), claimToken);
            meterRegistry.counter("projection.worker.process.total",
                    "type", job.projectionType().name(), "result", acked ? "success" : "superseded").increment();
            log.info("PROJECTION_JOB_COMPLETED id={} key={} revision={} acked={} supersededReleased={} elapsedMs={}",
                    job.id(), job.projectionKey(), job.revision(), acked, released, elapsedMillis(startedAt));
        } catch (IllegalArgumentException exception) {
            boolean dead = outboxService.dead(job, exception, claimToken);
            boolean released = !dead && outboxService.releaseSuperseded(job.id(), job.revision(), claimToken);
            meterRegistry.counter("projection.worker.process.total",
                    "type", job.projectionType().name(), "result", dead ? "dead" : "superseded").increment();
            log.error("PROJECTION_JOB_DEAD id={} key={} revision={} markedDead={} supersededReleased={}",
                    job.id(), job.projectionKey(), job.revision(), dead, released, exception);
        } catch (RuntimeException exception) {
            if (job.projectionType() == ProjectionType.NOTIFICATION_CREATE
                    && job.retryCount() + 1 >= notificationMaxAttempts) {
                outboxService.dead(job, exception, claimToken);
                log.error("Notification command exhausted retries id={}", job.id());
                return;
            }
            Duration delay = retryPolicy.nextDelay(job.retryCount());
            boolean scheduled = outboxService.retry(job, delay, exception, claimToken);
            boolean released = !scheduled && outboxService.releaseSuperseded(job.id(), job.revision(), claimToken);
            meterRegistry.counter("projection.worker.process.total",
                    "type", job.projectionType().name(), "result", scheduled ? "retry" : "superseded").increment();
            meterRegistry.counter("projection.worker.redis.failure",
                    "type", job.projectionType().name()).increment();
            log.warn("PROJECTION_JOB_RETRY id={} key={} revision={} retryCount={} delayMs={} scheduled={} supersededReleased={}",
                    job.id(), job.projectionKey(), job.revision(), job.retryCount() + 1,
                    delay.toMillis(), scheduled, released, exception);
        }
    }

    /**
     * Tác dụng: Thực hiện logic elapsedMillis của lớp hiện tại.
     * Input: Nhận long startedAt từ caller hoặc request.
     * Output: Trả về giá trị long biểu thị kết quả tính toán hoặc số lượng.
     */
    private long elapsedMillis(long startedAt) {
        return (System.nanoTime() - startedAt) / 1_000_000L;
    }
}


