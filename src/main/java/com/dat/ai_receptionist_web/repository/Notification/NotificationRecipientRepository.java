package com.dat.ai_receptionist_web.repository.Notification;

import com.dat.ai_receptionist_web.domain.Notification.NotificationRecipient;
import com.dat.ai_receptionist_web.enums.Notification.NotificationType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface NotificationRecipientRepository extends JpaRepository<NotificationRecipient, UUID> {
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("delete from NotificationRecipient nr where nr.notification.notificationId in :notificationIds")
    void deleteByNotificationIds(@Param("notificationIds") Collection<UUID> notificationIds);

    @Query(value = """
            select nr
            from NotificationRecipient nr
            join fetch nr.notification
            join fetch nr.recipientUser
            left join fetch nr.contextPerson
            where nr.notification.publishStatus is null and nr.notification.audienceSpec is null
              and (nr.notification.notificationKey is null
                   or nr.notification.notificationKey not in ('MANUAL_ANNOUNCEMENT', 'URGENT_ANNOUNCEMENT'))
            """,
            countQuery = """
                    select count(nr)
                    from NotificationRecipient nr
                    where nr.notification.publishStatus is null and nr.notification.audienceSpec is null
                      and (nr.notification.notificationKey is null
                           or nr.notification.notificationKey not in ('MANUAL_ANNOUNCEMENT', 'URGENT_ANNOUNCEMENT'))
                    """)
    Page<NotificationRecipient> findAllDetailed(Pageable pageable);

    @EntityGraph(attributePaths = {"notification", "recipientUser", "contextPerson"})
    @Query("""
            select nr
            from NotificationRecipient nr
            where nr.recipientUser.userId = :userId
              and nr.notification.revokedAt is null
              and (
                (:activePersonId is null and nr.contextPerson is null)
                or
                (:activePersonId is not null and (
                    nr.contextPerson is null or nr.contextPerson.personId = :activePersonId
                ))
              )
              and (:read is null or nr.read = :read)
              and (:type is null or nr.notification.notificationType = :type)
              and (
                :search is null
                or lower(nr.notification.title) like cast(:search as string)
                or lower(nr.notification.body) like cast(:search as string)
              )
            order by nr.createdAt desc, nr.notificationRecipientId desc
            """)
    Page<NotificationRecipient> findMine(
            @Param("userId") UUID userId,
            @Param("activePersonId") UUID activePersonId,
            @Param("read") Boolean read,
            @Param("type") NotificationType type,
            @Param("search") String search,
            Pageable pageable
    );

    @EntityGraph(attributePaths = {"notification", "recipientUser", "contextPerson"})
    @Query("""
            select nr
            from NotificationRecipient nr
            where nr.notificationRecipientId = :id
              and nr.recipientUser.userId = :userId
              and (
                (:activePersonId is null and nr.contextPerson is null)
                or
                (:activePersonId is not null and (nr.contextPerson is null or nr.contextPerson.personId = :activePersonId))
              )
            """)
    Optional<NotificationRecipient> findMineById(
            @Param("id") UUID id,
            @Param("userId") UUID userId,
            @Param("activePersonId") UUID activePersonId);

    @Query("""
            select count(nr)
            from NotificationRecipient nr
            where nr.recipientUser.userId = :userId
              and nr.read = false
              and nr.notification.revokedAt is null
              and (
                (:activePersonId is null and nr.contextPerson is null)
                or
                (:activePersonId is not null and (nr.contextPerson is null or nr.contextPerson.personId = :activePersonId))
              )
            """)
    long countUnreadMine(
            @Param("userId") UUID userId,
            @Param("activePersonId") UUID activePersonId);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update NotificationRecipient nr
            set nr.read = true,
                nr.readAt = :readAt
            where nr.notificationRecipientId = :id
              and nr.recipientUser.userId = :userId
              and nr.read = false
              and (
                (:activePersonId is null and nr.contextPerson is null)
                or
                (:activePersonId is not null and (nr.contextPerson is null or nr.contextPerson.personId = :activePersonId))
              )
            """)
    int markRead(
            @Param("id") UUID id,
            @Param("userId") UUID userId,
            @Param("activePersonId") UUID activePersonId,
            @Param("readAt") java.time.LocalDateTime readAt);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update NotificationRecipient nr
            set nr.read = true,
                nr.readAt = :readAt
            where nr.recipientUser.userId = :userId
              and nr.read = false
              and not exists (select 1 from Notification rn
                              where rn.notificationId = nr.notification.notificationId and rn.revokedAt is not null)
              and (
                (:activePersonId is null and nr.contextPerson is null)
                or
                (:activePersonId is not null and (nr.contextPerson is null or nr.contextPerson.personId = :activePersonId))
              )
            """)
    int markAllRead(
            @Param("userId") UUID userId,
            @Param("activePersonId") UUID activePersonId,
            @Param("readAt") java.time.LocalDateTime readAt);
}
