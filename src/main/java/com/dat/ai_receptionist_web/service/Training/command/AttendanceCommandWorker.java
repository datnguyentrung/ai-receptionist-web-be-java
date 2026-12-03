package com.dat.ai_receptionist_web.service.Training.command;

import com.dat.ai_receptionist_web.config.RabbitMQConfig;
import com.dat.ai_receptionist_web.dto.Training.FaceCheckInResponse;
import com.dat.ai_receptionist_web.dto.Training.command.SessionAttendanceCommandMessage;
import com.dat.ai_receptionist_web.error.ApiException;
import com.dat.ai_receptionist_web.error.code.GeneralErrorCode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
@Slf4j
public class AttendanceCommandWorker {
    private final AttendanceCommandStore store;
    private final SessionAttendanceCommandExecutor sessionAttendanceCommandExecutor;

    @RabbitListener(
            queues = RabbitMQConfig.SESSION_ATTENDANCE_COMMAND_QUEUE,
            containerFactory = "rabbitListenerContainerFactory",
            errorHandler = "rabbitMQErrorHandler"
    )
    public void handleSessionAttendance(SessionAttendanceCommandMessage message) {
        com.dat.ai_receptionist_web.context.TenantContext.runWithTenant(
                java.util.Objects.requireNonNull(message.tenantId(), "Missing tenantId in SessionAttendanceCommandMessage"),
                () -> processSessionAttendance(message));
    }

    private void processSessionAttendance(SessionAttendanceCommandMessage message) {
        log.info("Processing session attendance command requestId={} type={}",
                message.requestId(), message.type());
        if (!store.markProcessing(message.requestId())) {
            log.info("Ignoring terminal session attendance command requestId={}", message.requestId());
            return;
        }
        try {
            Object result = sessionAttendanceCommandExecutor.execute(message.requestId(), message.type());
            store.markSucceeded(message.requestId(), result);
        } catch (ApiException exception) {
            log.warn("Session attendance command rejected requestId={} type={} errorCode={}",
                    message.requestId(), message.type(), exception.getErrorCode().code(), exception);
            store.markFailed(message.requestId(), new FaceCheckInResponse.ErrorSummary(
                    exception.getErrorCode().code(),
                    exception.getErrorCode().title(),
                    exception.responseDetail()
            ));
        } catch (RuntimeException exception) {
            log.error("Session attendance command failed requestId={} type={}",
                    message.requestId(), message.type(), exception);
            store.markFailed(message.requestId(), new FaceCheckInResponse.ErrorSummary(
                    GeneralErrorCode.INTERNAL_SERVER_ERROR.code(),
                    GeneralErrorCode.INTERNAL_SERVER_ERROR.title(),
                    GeneralErrorCode.INTERNAL_SERVER_ERROR.defaultDetail()
            ));
        }
    }
}
