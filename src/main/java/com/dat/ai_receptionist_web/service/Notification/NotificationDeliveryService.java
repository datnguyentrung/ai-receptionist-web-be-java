package com.dat.ai_receptionist_web.service.Notification;

import com.dat.ai_receptionist_web.config.RabbitMQConfig;
import com.dat.ai_receptionist_web.context.TenantContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Service;

import java.util.UUID;

@Service
@RequiredArgsConstructor
@Slf4j
public class NotificationDeliveryService {
    private final RabbitTemplate rabbitTemplate;

    static final String PROJECTION_PREFIX = "projection:";

    public void signalAfterCommit() {
        signalAfterCommit(TenantContext.requireTenantId().toString());
    }

    public void signalProjectionAfterCommit() {
        signalAfterCommit(PROJECTION_PREFIX + TenantContext.requireTenantId());
    }

    private void signalAfterCommit(String signal) {
        TransactionAfterCommitExecutor.afterSuccessfulCommit(signal, () -> {
            try {
                rabbitTemplate.convertAndSend(RabbitMQConfig.EXCHANGE_NAME,
                        RabbitMQConfig.NOTIFICATION_WAKE_ROUTING_KEY, signal);
            } catch (RuntimeException ex) {
                log.warn("Unable to publish notification wake signal {}. Recovery will scan the queue.", signal, ex);
            }
        });
    }
}
