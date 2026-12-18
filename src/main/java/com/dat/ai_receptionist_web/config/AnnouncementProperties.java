package com.dat.ai_receptionist_web.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/** Cấu hình Manual Announcement (prefix app.announcement). Mặc định khớp độ dài cột database. */
@Getter
@Setter
@Component
@ConfigurationProperties(prefix = "app.announcement")
public class AnnouncementProperties {
    private int maxTitleLength = 150;
    private int maxBodyLength = 1000;
    private int maxTargets = 50;
    private int maxPageSize = 100;
    /** Số announcement tối đa một người gửi được tạo trong rateLimitWindowMinutes. */
    private int rateLimitPerWindow = 20;
    private int rateLimitWindowMinutes = 10;
    /**
     * Khóa HMAC-SHA256 ký preview token (env APP_ANNOUNCEMENT_PREVIEW_TOKEN_SECRET). KHÔNG đặt giá trị trong mã nguồn.
     * Rỗng hoặc ngắn hơn {@link #MIN_PREVIEW_SECRET_LENGTH} ký tự ⇒ tính năng token bị tắt (previewToken=null) và
     * cảnh báo được ghi log; luồng legacy (không token) vẫn chạy khi {@link #requirePreviewToken} = false.
     */
    private String previewTokenSecret = "";
    /** Thời gian sống của preview token (giây). */
    private int previewTokenTtlSeconds = 600;
    /** true ⇒ send bắt buộc có preview token hợp lệ (400 ANNOUNCEMENT_PREVIEW_REQUIRED nếu thiếu). */
    private boolean requirePreviewToken = false;
    /** Nhắc người chưa đọc (app.announcement.remind.*). */
    private Remind remind = new Remind();

    /** Hẹn giờ (app.announcement.scheduled.*). */
    private Scheduled scheduled = new Scheduled();

    @Getter
    @Setter
    public static class Scheduled {
        private boolean enabled = true;
        /** scheduledAt phải >= now + minLeadMinutes. */
        private int minLeadMinutes = 1;
        /** scheduledAt phải <= now + maxDaysAhead. */
        private int maxDaysAhead = 30;
        private long pollDelayMs = 30000;
        private int leaseSeconds = 300;
        private int batchSize = 20;
        /** Số lần claim tối đa (worker chết giữa chừng) trước khi đánh dấu FAILED. */
        private int maxAttempts = 3;
        /** Lịch quá hạn quá số phút này (sau downtime / bật lại cờ) ⇒ FAILED SCHEDULE_EXPIRED, không gửi muộn. */
        private int maxLatenessMinutes = 60;
        /** Số lịch đang chờ (SCHEDULED/PROCESSING) tối đa mỗi người tạo. */
        private int maxPendingPerUser = 20;
        /** Tập người nhận lúc chạy tăng quá % này VÀ quá số tài khoản tuyệt đối dưới đây ⇒ FAILED AUDIENCE_CHANGED. */
        private int audienceGrowthPercent = 50;
        private int audienceGrowthMinAccounts = 20;
    }

    @Getter
    @Setter
    public static class Remind {
        /** Khoảng chờ tối thiểu giữa hai lần nhắc của cùng một announcement. */
        private int cooldownHours = 24;
        /** Số lần nhắc tối đa cho một announcement. */
        private int maxCount = 3;
    }

    private boolean workerEnabled = true;
    private long workerPollDelayMs = 60000;
    private int workerMaxBatches = 10;
    private int workerBatchSize = 200;
    private int leaseSeconds = 120;
    private int leaseSendReserveSeconds = 30;

    /** Tùy chọn: có Environment thì kiểm tra profile prod/production (repo chưa có profile riêng ⇒ chỉ WARN ngoài prod). */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private transient org.springframework.core.env.Environment environment;

    void setEnvironmentForTest(org.springframework.core.env.Environment environment) {
        this.environment = environment;
    }

    @jakarta.annotation.PostConstruct
    void validateWorkerConfiguration() {
        if (leaseSendReserveSeconds < 1 || leaseSeconds <= leaseSendReserveSeconds
                || workerBatchSize < 1 || workerMaxBatches < 1 || maxAttempts < 1
                || manualRetryMaxAttempts < maxAttempts || workerPollDelayMs < 1 || backoffBaseSeconds < 1 || backoffMaxSeconds < backoffBaseSeconds) {
            throw new IllegalArgumentException("Invalid notification worker lease, retry or batch configuration");
        }
        if (scheduled == null || scheduled.minLeadMinutes < 1 || scheduled.maxDaysAhead < 1 || scheduled.maxDaysAhead > 365
                || scheduled.leaseSeconds < 30 || scheduled.batchSize < 1 || scheduled.maxAttempts < 1
                || scheduled.maxLatenessMinutes < 1 || scheduled.maxPendingPerUser < 1
                || scheduled.audienceGrowthPercent < 0 || scheduled.audienceGrowthMinAccounts < 0) {
            throw new IllegalArgumentException("Invalid app.announcement.scheduled configuration");
        }
        if (remind == null || remind.cooldownHours < 0 || remind.maxCount < 0 || remind.maxCount > 20) {
            throw new IllegalArgumentException("Invalid app.announcement.remind configuration");
        }
        if (previewTokenTtlSeconds < 30 || previewTokenTtlSeconds > 3600) {
            throw new IllegalArgumentException("app.announcement.preview-token-ttl-seconds must be between 30 and 3600");
        }
        if (!isPreviewTokenEnabled()) {
            if (environment != null && environment.acceptsProfiles(
                    org.springframework.core.env.Profiles.of("prod", "production"))) {
                throw new IllegalStateException("app.announcement.preview-token-secret (>= " + MIN_PREVIEW_SECRET_LENGTH
                        + " chars, env APP_ANNOUNCEMENT_PREVIEW_TOKEN_SECRET) is mandatory in the prod profile");
            }
            if (requirePreviewToken) {
                throw new IllegalStateException("app.announcement.require-preview-token=true needs "
                        + "app.announcement.preview-token-secret (>= " + MIN_PREVIEW_SECRET_LENGTH + " chars)");
            }
            org.slf4j.LoggerFactory.getLogger(AnnouncementProperties.class).warn(
                    "[ANNOUNCEMENT] preview-token-secret is missing or shorter than {} chars: preview tokens are DISABLED "
                            + "(previewToken=null, legacy send flow stays active). Set APP_ANNOUNCEMENT_PREVIEW_TOKEN_SECRET.",
                    MIN_PREVIEW_SECRET_LENGTH);
        }
    }

    public static final int MIN_PREVIEW_SECRET_LENGTH = 32;

    /** Token chỉ được phát hành/kiểm tra khi có secret đủ mạnh. */
    public boolean isPreviewTokenEnabled() {
        return previewTokenSecret != null && previewTokenSecret.length() >= MIN_PREVIEW_SECRET_LENGTH;
    }
    private int maxAttempts = 5;
    private int manualRetryMaxAttempts = 15;
    private int backoffBaseSeconds = 30;
    private int backoffMaxSeconds = 1800;
}
