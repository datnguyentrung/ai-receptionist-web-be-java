package com.dat.ai_receptionist_web.service.Marketing;

import com.dat.ai_receptionist_web.domain.Catalog.Course;
import com.dat.ai_receptionist_web.domain.Core.Person;
import com.dat.ai_receptionist_web.domain.Marketing.MarketingSocialAccount;
import com.dat.ai_receptionist_web.domain.Marketing.MarketingTarget;
import com.dat.ai_receptionist_web.enums.Catalog.CourseStatus;
import com.dat.ai_receptionist_web.enums.Core.PersonStatus;
import com.dat.ai_receptionist_web.repository.Catalog.CourseRepository;
import com.dat.ai_receptionist_web.repository.Core.PersonRepository;
import com.dat.ai_receptionist_web.repository.Marketing.MarketingAnalyticsRepository;
import com.dat.ai_receptionist_web.repository.Marketing.MarketingSocialAccountRepository;
import com.dat.ai_receptionist_web.repository.Marketing.MarketingTargetRepository;
import com.dat.ai_receptionist_web.repository.Training.StudentEnrollmentRepository;
import com.dat.ai_receptionist_web.service.Core.TenantJobRunner;
import com.dat.ai_receptionist_web.service.Notification.engine.GenericNotificationCommand;
import com.dat.ai_receptionist_web.service.Notification.engine.NotificationEventCode;
import com.dat.ai_receptionist_web.service.Notification.engine.NotificationFormatters;
import com.dat.ai_receptionist_web.service.Notification.engine.NotificationRecipients;
import com.dat.ai_receptionist_web.service.Notification.engine.NotificationScheduleCoordinator;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.Year;
import java.time.temporal.ChronoUnit;
import java.util.*;

@Component
@RequiredArgsConstructor
public class MarketingAndCoreNotificationScheduler {
    private final TenantJobRunner tenantJobRunner;
    private final NotificationScheduleCoordinator coordinator;
    private final MarketingTargetRepository targetRepository;
    private final MarketingAnalyticsRepository analyticsRepository;
    private final MarketingSocialAccountRepository socialAccountRepository;
    private final CourseRepository courseRepository;
    private final StudentEnrollmentRepository enrollmentRepository;
    private final PersonRepository personRepository;

    @Scheduled(cron = "${app.background.marketing-notifications-cron:0 0 8 * * *}", zone = "Asia/Ho_Chi_Minh")
    public void runDailyNotifications() {
        tenantJobRunner.runForAllActiveTenants("marketing-core-daily", this::processDailyTenant);
    }

    void processDailyTenant(UUID tenantId) {
        LocalDate today = coordinator.now().toLocalDate();
        processMarketingTargets(tenantId, today);
        processSocialTokenExpiry(tenantId, today);
        processCourseCapacity(tenantId, today);
        processBirthdays(tenantId, today);
    }

    private void processMarketingTargets(UUID tenantId, LocalDate today) {
        List<MarketingTarget> targets = targetRepository.findByTenantId(tenantId);
        if (targets.isEmpty()) {
            return;
        }
        Map<UUID, Long> actualByTargetId = analyticsRepository.targetActuals(
                tenantId, targets.stream().map(MarketingTarget::getMarketingTargetId).toList(), null);
        for (MarketingTarget target : targets) {
            long actual = actualByTargetId.getOrDefault(target.getMarketingTargetId(), 0L);
            String periodLabel = NotificationFormatters.formatDate(target.getPeriodStart())
                    + " - " + NotificationFormatters.formatDate(target.getPeriodEnd());
            NotificationRecipients recipients = target.getUser() != null
                    ? NotificationRecipients.user(target.getUser().getUserId())
                    : NotificationRecipients.permissions("MARKETING_TARGET_READ");
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("marketingTargetId", target.getMarketingTargetId());
            if (target.getMarketingTeam() != null) {
                payload.put("marketingTeamId", target.getMarketingTeam().getMarketingTeamId());
            }

            // MK04: Target achieved
            if (actual >= target.getTargetValue()) {
                coordinator.fireOnce(NotificationEventCode.MARKETING_TARGET_ACHIEVED, target.getMarketingTargetId(), () ->
                        new GenericNotificationCommand(
                                NotificationEventCode.MARKETING_TARGET_ACHIEVED,
                                null,
                                target.getMarketingTargetId().toString(),
                                "MK04:" + target.getMarketingTargetId(),
                                recipients,
                                Map.of(
                                        "targetTypeLabel", target.getTargetType().name(),
                                        "periodLabel", periodLabel,
                                        "actualValue", actual,
                                        "targetValue", target.getTargetValue()),
                                payload,
                                null));
            } else if (target.getPeriodEnd() != null) {
                long remainingDays = ChronoUnit.DAYS.between(today, target.getPeriodEnd());
                // MK03: 2 days before deadline and not yet achieved
                if (remainingDays == 2) {
                    coordinator.fireOnce(NotificationEventCode.MARKETING_TARGET_DEADLINE_APPROACHING, target.getMarketingTargetId(), () ->
                            new GenericNotificationCommand(
                                    NotificationEventCode.MARKETING_TARGET_DEADLINE_APPROACHING,
                                    null,
                                    target.getMarketingTargetId().toString(),
                                    "MK03:" + target.getMarketingTargetId(),
                                    recipients,
                                    Map.of(
                                            "actualValue", actual,
                                            "targetValue", target.getTargetValue(),
                                            "targetTypeLabel", target.getTargetType().name(),
                                            "remainingDays", remainingDays),
                                    payload,
                                    null));
                }
            }

            // MK05: Period summary 1 day after periodEnd
            if (target.getPeriodEnd() != null && target.getPeriodEnd().plusDays(1).equals(today)) {
                coordinator.fireOnce(NotificationEventCode.MARKETING_TARGET_PERIOD_SUMMARY, target.getMarketingTargetId(), () ->
                        new GenericNotificationCommand(
                                NotificationEventCode.MARKETING_TARGET_PERIOD_SUMMARY,
                                null,
                                target.getMarketingTargetId().toString(),
                                "MK05:" + target.getMarketingTargetId(),
                                recipients,
                                Map.of(
                                        "periodLabel", periodLabel,
                                        "targetTypeLabel", target.getTargetType().name(),
                                        "actualValue", actual,
                                        "targetValue", target.getTargetValue()),
                                payload,
                                null));
            }
        }
    }

    private void processSocialTokenExpiry(UUID tenantId, LocalDate today) {
        for (MarketingSocialAccount account : socialAccountRepository.findByTenantIdAndActiveTrueAndTokenExpiresAtIsNotNull(tenantId)) {
            long remainingDays = ChronoUnit.DAYS.between(today, account.getTokenExpiresAt().toLocalDate());
            if (remainingDays == 7 || remainingDays == 1) {
                UUID occId = UUID.nameUUIDFromBytes(("MK11:" + account.getMarketingSocialAccountId() + ":" + remainingDays).getBytes());
                coordinator.fireOnce(NotificationEventCode.MARKETING_SOCIAL_TOKEN_EXPIRING, occId, () ->
                        new GenericNotificationCommand(
                                NotificationEventCode.MARKETING_SOCIAL_TOKEN_EXPIRING,
                                null,
                                account.getMarketingSocialAccountId().toString(),
                                "MK11:" + account.getMarketingSocialAccountId() + ":" + remainingDays,
                                NotificationRecipients.permissions("MARKETING_SOCIAL_ACCOUNT_READ"),
                                Map.of(
                                        "accountDisplayName", account.getDisplayName(),
                                        "remainingDays", remainingDays),
                                Map.of("marketingSocialAccountId", account.getMarketingSocialAccountId()),
                                null));
            }
        }
    }

    private void processCourseCapacity(UUID tenantId, LocalDate today) {
        int thresholdPct = coordinator.getIntParam(tenantId, NotificationEventCode.COURSE_CAPACITY_WARNING, "thresholdPercent", 90);
        List<Course> courses = courseRepository.findAllByTenantIdAndStatus(tenantId, CourseStatus.ACTIVE)
                .stream().filter(course -> course.getCapacity() > 0).toList();
        if (courses.isEmpty()) return;
        Map<UUID, Long> occupiedByCourse = new HashMap<>();
        enrollmentRepository.countCurrentStudentsByCourseIds(courses.stream().map(Course::getCourseId).toList(), today)
                .forEach(row -> occupiedByCourse.put(row.getCourseId(), row.getStudentCount()));
        for (Course course : courses) {
            int occupied = Math.toIntExact(occupiedByCourse.getOrDefault(course.getCourseId(), 0L));
            int pct = (occupied * 100) / course.getCapacity();
            if (pct >= thresholdPct) {
                coordinator.fireOnce(NotificationEventCode.COURSE_CAPACITY_WARNING, course.getCourseId(), () ->
                        new GenericNotificationCommand(
                                NotificationEventCode.COURSE_CAPACITY_WARNING,
                                null,
                                course.getCourseId().toString(),
                                "CO01:" + course.getCourseId() + ":" + thresholdPct,
                                NotificationRecipients.permissions("COURSE_READ"),
                                Map.of(
                                        "courseName", course.getName(),
                                        "occupiedCount", occupied,
                                        "capacity", course.getCapacity()),
                                Map.of("courseId", course.getCourseId()),
                                null));
            } else {
                coordinator.stopReminder(NotificationEventCode.COURSE_CAPACITY_WARNING, course.getCourseId());
            }
        }
    }

    private void processBirthdays(UUID tenantId, LocalDate today) {
        for (Person person : personRepository.findAllByTenantIdAndStatus(tenantId, PersonStatus.ACTIVE)) {
            if (person.getBirthDate() == null) continue;
            boolean matchesToday = person.getBirthDate().getMonth() == today.getMonth()
                    && person.getBirthDate().getDayOfMonth() == today.getDayOfMonth();
            boolean leapDayFallback = !Year.isLeap(today.getYear())
                    && person.getBirthDate().getMonthValue() == 2
                    && person.getBirthDate().getDayOfMonth() == 29
                    && today.getMonthValue() == 2
                    && today.getDayOfMonth() == 28;
            if (matchesToday || leapDayFallback) {
                UUID occId = UUID.nameUUIDFromBytes(("CO02:" + person.getPersonId() + ":" + today.getYear()).getBytes());
                coordinator.fireOnce(NotificationEventCode.STUDENT_BIRTHDAY, occId, () ->
                        new GenericNotificationCommand(
                                NotificationEventCode.STUDENT_BIRTHDAY,
                                null,
                                person.getPersonId().toString(),
                                "CO02:" + person.getPersonId() + ":" + today.getYear(),
                                NotificationRecipients.person(person.getPersonId()),
                                Map.of("studentName", person.getFullName()),
                                Map.of("personId", person.getPersonId()),
                                null));
            }
        }
    }
}
