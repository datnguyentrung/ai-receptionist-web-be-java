package com.dat.ai_receptionist_web.service.Projection;

import com.dat.ai_receptionist_web.service.Notification.NotificationDeliveryService;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class ProjectionOutboxServiceEventTest {

    private final JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
    private final NotificationDeliveryService wakePublisher = mock(NotificationDeliveryService.class);
    private final ProjectionOutboxService service = new ProjectionOutboxService(jdbcTemplate, wakePublisher);

    @Test
    void cacheInvalidationEvents_useUniqueKeysAndPlainInsert() {
        UUID tenantId = UUID.randomUUID();

        service.enqueueCacheInvalidationInCurrentTx(tenantId, "rbac", false);
        service.enqueueCacheInvalidationInCurrentTx(tenantId, "rbac", false);

        ArgumentCaptor<Object[]> args = ArgumentCaptor.forClass(Object[].class);
        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(jdbcTemplate, times(2)).update(sql.capture(), args.capture());

        assertThat(sql.getAllValues()).allSatisfy(s -> {
            assertThat(s).doesNotContain("ON CONFLICT");
            assertThat(s.chars().filter(c -> c == '?').count()).isEqualTo(6);
        });
        String key1 = (String) args.getAllValues().get(0)[2];
        String key2 = (String) args.getAllValues().get(1)[2];
        assertThat(key1).startsWith("cache:inv:tenant:" + tenantId + ":RBAC:");
        assertThat(key1).isNotEqualTo(key2);
        verify(wakePublisher, times(2)).signalProjectionAfterCommit();
    }

    @Test
    void authRevokeEvents_ofSameSessionAreNeverCoalesced() {
        UUID tenantId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();

        service.enqueueAuthRevokeInvalidation(tenantId, sessionId, userId, true);
        service.enqueueAuthRevokeInvalidation(tenantId, sessionId, userId, false);

        ArgumentCaptor<Object[]> args = ArgumentCaptor.forClass(Object[].class);
        verify(jdbcTemplate, times(2)).update(anyString(), args.capture());
        String key1 = (String) args.getAllValues().get(0)[2];
        String key2 = (String) args.getAllValues().get(1)[2];
        assertThat(key1).contains(":true:");
        assertThat(key2).contains(":false:");
        assertThat(key1).isNotEqualTo(key2);
        assertThat((String) args.getAllValues().get(0)[5]).contains("\"revoked\":true");
    }
}
