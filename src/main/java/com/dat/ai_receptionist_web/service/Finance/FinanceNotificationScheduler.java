package com.dat.ai_receptionist_web.service.Finance;

import com.dat.ai_receptionist_web.domain.Finance.Wallet;
import com.dat.ai_receptionist_web.domain.Finance.WalletTopUpRequest;
import com.dat.ai_receptionist_web.domain.Training.StudentEnrollment;
import com.dat.ai_receptionist_web.enums.Finance.WalletTopUpRequestStatus;
import com.dat.ai_receptionist_web.enums.Training.StudentEnrollmentStatus;
import com.dat.ai_receptionist_web.repository.Finance.WalletRepository;
import com.dat.ai_receptionist_web.repository.Finance.WalletTopUpRequestRepository;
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

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

@Component
@RequiredArgsConstructor
public class FinanceNotificationScheduler {
    private final TenantJobRunner tenantJobRunner;
    private final NotificationScheduleCoordinator coordinator;
    private final WalletTopUpRequestRepository topUpRepository;
    private final StudentEnrollmentRepository enrollmentRepository;
    private final WalletRepository walletRepository;

    @Scheduled(cron = "${app.background.finance-topup-cron:0 */5 * * * *}", zone = "Asia/Ho_Chi_Minh")
    public void runTopUpOverdueChecks() {
        tenantJobRunner.runForAllActiveTenants("finance-topup-overdue", this::processTopUpOverdue);
    }

    @Scheduled(cron = "${app.background.finance-renewal-cron:0 0 9 * * *}", zone = "Asia/Ho_Chi_Minh")
    public void runRenewalWalletChecks() {
        tenantJobRunner.runForAllActiveTenants("finance-renewal-balance", this::processInsufficientForRenewal);
    }

    void processTopUpOverdue(UUID tenantId) {
        LocalDateTime now = coordinator.now();
        int overdueMinutes = coordinator.getIntParam(tenantId, NotificationEventCode.WALLET_TOP_UP_REVIEW_OVERDUE, "overdueMinutes", 30);
        int repeatMinutes = coordinator.getIntParam(tenantId, NotificationEventCode.WALLET_TOP_UP_REVIEW_OVERDUE, "repeatMinutes", 30);
        LocalDateTime cutoff = now.minusMinutes(overdueMinutes);

        List<WalletTopUpRequest> overdueRequests = topUpRepository.findByTenantIdAndStatusAndCreatedAtBefore(
                tenantId, WalletTopUpRequestStatus.PENDING, cutoff);
        for (WalletTopUpRequest req : overdueRequests) {
            if (req.getWallet() == null || req.getWallet().getPerson() == null) continue;
            coordinator.fireRepeated(
                    NotificationEventCode.WALLET_TOP_UP_REVIEW_OVERDUE,
                    req.getTopUpRequestId(),
                    Duration.ofMinutes(repeatMinutes),
                    () -> new GenericNotificationCommand(
                            NotificationEventCode.WALLET_TOP_UP_REVIEW_OVERDUE,
                            null,
                            req.getTopUpRequestId().toString(),
                            null,
                            NotificationRecipients.permissions("WALLET_TOP_UP_REVIEW"),
                            Map.of(
                                    "studentName", req.getWallet().getPerson().getFullName(),
                                    "amountLabel", NotificationFormatters.formatMoneyVnd(req.getAmount())),
                            Map.of(
                                    "topUpRequestId", req.getTopUpRequestId(),
                                    "walletId", req.getWallet().getWalletId(),
                                    "personId", req.getWallet().getPerson().getPersonId()),
                            null));
        }
    }

    void processInsufficientForRenewal(UUID tenantId) {
        LocalDate today = coordinator.now().toLocalDate();
        Set<UUID> personsWithNextPlan = new HashSet<>();
        for (StudentEnrollment pending : enrollmentRepository.findByTenantIdAndStatus(tenantId, StudentEnrollmentStatus.PENDING_START)) {
            if (pending.getStudentPerson() != null) {
                personsWithNextPlan.add(pending.getStudentPerson().getPersonId());
            }
        }
        List<StudentEnrollment> candidates = enrollmentRepository.findRenewalCandidates(tenantId, today, today.plusDays(7))
                .stream().filter(active -> active.getStudentPerson() != null
                        && !personsWithNextPlan.contains(active.getStudentPerson().getPersonId())).toList();
        if (candidates.isEmpty()) return;
        Set<UUID> personIds = new HashSet<>();
        candidates.forEach(active -> personIds.add(active.getStudentPerson().getPersonId()));
        Map<UUID, Wallet> wallets = new java.util.HashMap<>();
        walletRepository.findByPerson_PersonIdIn(personIds)
                .forEach(wallet -> wallets.putIfAbsent(wallet.getPerson().getPersonId(), wallet));
        for (StudentEnrollment active : candidates) {
            UUID personId = active.getStudentPerson().getPersonId();
            var plan = active.getCoursePurchase() != null ? active.getCoursePurchase().getTrainingPlan() : null;
            if (plan == null || plan.getFinalPrice() == null) continue;
            Wallet wallet = wallets.get(personId);
            if (wallet == null || wallet.getBalance() == null) continue;
            if (wallet.getBalance().compareTo(plan.getFinalPrice()) < 0) {
                String planLabel = plan.getCourse() != null ? plan.getCourse().getName() : "Gói tập";
                UUID occId = UUID.nameUUIDFromBytes(("FN10:" + active.getStudentEnrollmentId() + ":" + plan.getTrainingPlanId()).getBytes());
                coordinator.fireOnce(NotificationEventCode.WALLET_INSUFFICIENT_FOR_RENEWAL, occId, () ->
                        new GenericNotificationCommand(
                                NotificationEventCode.WALLET_INSUFFICIENT_FOR_RENEWAL,
                                null,
                                wallet.getWalletId().toString(),
                                "FN10:" + active.getStudentEnrollmentId() + ":" + plan.getTrainingPlanId(),
                                NotificationRecipients.person(personId),
                                Map.of(
                                        "studentName", active.getStudentPerson().getFullName(),
                                        "planLabel", planLabel),
                                Map.of(
                                        "walletId", wallet.getWalletId(),
                                        "personId", personId,
                                        "studentEnrollmentId", active.getStudentEnrollmentId(),
                                        "trainingPlanId", plan.getTrainingPlanId()),
                                null));
            }
        }
    }
}
