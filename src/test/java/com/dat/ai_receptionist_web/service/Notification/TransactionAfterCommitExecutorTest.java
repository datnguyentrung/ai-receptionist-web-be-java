package com.dat.ai_receptionist_web.service.Notification;

import org.junit.jupiter.api.Test;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;

class TransactionAfterCommitExecutorTest {
    @Test
    void wakesRabbitOnlyAfterCommitAndCoalescesTheSameTenantSignal() {
        var rabbit = org.mockito.Mockito.mock(org.springframework.amqp.rabbit.core.RabbitTemplate.class);
        var publisher = new NotificationDeliveryService(rabbit);
        var manager = new CountingTransactionManager();
        var transaction = new TransactionTemplate(manager);
        var tenant = java.util.UUID.randomUUID();
        var otherTenant = java.util.UUID.randomUUID();

        transaction.executeWithoutResult(status -> {
            com.dat.ai_receptionist_web.context.TenantContext.runWithTenant(tenant, () -> {
                publisher.signalAfterCommit();
                publisher.signalAfterCommit();
            });
            com.dat.ai_receptionist_web.context.TenantContext.runWithTenant(otherTenant, publisher::signalAfterCommit);
            org.mockito.Mockito.verifyNoInteractions(rabbit);
        });

        String exchange = com.dat.ai_receptionist_web.config.RabbitMQConfig.EXCHANGE_NAME;
        String routingKey = com.dat.ai_receptionist_web.config.RabbitMQConfig.NOTIFICATION_WAKE_ROUTING_KEY;
        org.mockito.Mockito.verify(rabbit).convertAndSend(exchange, routingKey, tenant.toString());
        org.mockito.Mockito.verify(rabbit).convertAndSend(exchange, routingKey, otherTenant.toString());
        org.mockito.Mockito.verifyNoMoreInteractions(rabbit);
        assertThat(manager.beginCount).isEqualTo(1);

        transaction.executeWithoutResult(status -> {
            com.dat.ai_receptionist_web.context.TenantContext.runWithTenant(tenant, publisher::signalAfterCommit);
            status.setRollbackOnly();
        });
        org.mockito.Mockito.verifyNoMoreInteractions(rabbit);
    }

    private static final class CountingTransactionManager extends AbstractPlatformTransactionManager {
        private int beginCount;

        @Override
        protected Object doGetTransaction() {
            return new Object();
        }

        @Override
        protected void doBegin(Object transaction, TransactionDefinition definition) {
            beginCount++;
        }

        @Override
        protected void doCommit(DefaultTransactionStatus status) {
        }

        @Override
        protected void doRollback(DefaultTransactionStatus status) {
        }
    }
}
