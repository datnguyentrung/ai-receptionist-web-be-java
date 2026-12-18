package com.dat.ai_receptionist_web.service.Notification;

import com.dat.ai_receptionist_web.domain.Notification.Notification;
import com.dat.ai_receptionist_web.domain.Notification.NotificationRecipient;
import com.dat.ai_receptionist_web.error.ApiException;
import com.dat.ai_receptionist_web.error.code.AnnouncementErrorCode;
import com.dat.ai_receptionist_web.mapper.Notification.NotificationRecipientMapper;
import com.dat.ai_receptionist_web.repository.Notification.NotificationRecipientRepository;
import com.dat.ai_receptionist_web.service.Security.access.AccessContext;
import com.dat.ai_receptionist_web.service.Security.access.CurrentAccessContextResolver;
import org.junit.jupiter.api.Test;
import org.mapstruct.factory.Mappers;
import org.springframework.data.jpa.repository.Query;

import java.lang.reflect.Method;
import java.time.LocalDateTime;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AnnouncementRevokeInboxTest {
    private static String query(String method) {
        for (Method m : NotificationRecipientRepository.class.getDeclaredMethods()) {
            if (m.getName().equals(method) && m.isAnnotationPresent(Query.class)) return m.getAnnotation(Query.class).value();
        }
        throw new AssertionError("no @Query on " + method);
    }

    @Test
    void everyInboxQueryThatCountsOrListsHidesRevokedAnnouncements() {
        assertThat(query("findMine")).contains("nr.notification.revokedAt is null");
        assertThat(query("countUnreadMine")).contains("nr.notification.revokedAt is null"); // badge không đếm thu hồi
        assertThat(query("markAllRead")).contains("rn.revokedAt is not null");
    }

    @Test
    void markReadOnARevokedAnnouncementIsRejectedAndDoesNotTouchTheRow() {
        NotificationRecipientRepository repo = mock(NotificationRecipientRepository.class);
        CurrentAccessContextResolver resolver = mock(CurrentAccessContextResolver.class);
        when(resolver.current()).thenReturn(new AccessContext(UUID.randomUUID(), UUID.randomUUID(), null,
                com.dat.ai_receptionist_web.enums.Security.RelationshipType.OWNER, Set.of(), Set.of()));
        Notification n = Notification.builder().notificationId(UUID.randomUUID()).revokedAt(LocalDateTime.now()).build();
        when(repo.findMineById(any(), any(), any())).thenReturn(Optional.of(NotificationRecipient.builder().notification(n).build()));
        NotificationRecipientService service = new NotificationRecipientService(repo,
                Mappers.getMapper(NotificationRecipientMapper.class), null, null, null, null, null, null, resolver);

        assertThatThrownBy(() -> service.markRead(UUID.randomUUID())).isInstanceOfSatisfying(ApiException.class,
                e -> assertThat(e.getErrorCode()).isEqualTo(AnnouncementErrorCode.ANNOUNCEMENT_REVOKED));
        org.mockito.Mockito.verify(repo, org.mockito.Mockito.never()).markRead(any(), any(), any(), any());
    }

    @Test
    void deepLinkToARevokedAnnouncementIs410WithoutContent() {
        NotificationRecipientRepository repo = mock(NotificationRecipientRepository.class);
        CurrentAccessContextResolver resolver = mock(CurrentAccessContextResolver.class);
        UUID user = UUID.randomUUID();
        when(resolver.current()).thenReturn(new AccessContext(user, UUID.randomUUID(), null,
                com.dat.ai_receptionist_web.enums.Security.RelationshipType.OWNER, Set.of(), Set.of()));
        Notification n = Notification.builder().notificationId(UUID.randomUUID()).title("bí mật").body("nội dung")
                .revokedAt(LocalDateTime.now()).build();
        when(repo.findMineById(any(), any(), any())).thenReturn(Optional.of(NotificationRecipient.builder().notification(n).build()));
        NotificationRecipientService service = new NotificationRecipientService(repo,
                Mappers.getMapper(NotificationRecipientMapper.class), null, null, null, null, null, null, resolver);

        assertThatThrownBy(() -> service.getMine(UUID.randomUUID())).isInstanceOfSatisfying(ApiException.class,
                e -> assertThat(e.getErrorCode()).isEqualTo(AnnouncementErrorCode.ANNOUNCEMENT_REVOKED));
    }
}
