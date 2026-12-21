package com.dat.ai_receptionist_web.service.Crm;

import com.dat.ai_receptionist_web.context.TenantContext;
import com.dat.ai_receptionist_web.domain.Core.Person;
import com.dat.ai_receptionist_web.domain.Crm.Lead;
import com.dat.ai_receptionist_web.dto.Crm.LeadDTO;
import com.dat.ai_receptionist_web.enums.Crm.LeadStatus;
import com.dat.ai_receptionist_web.enums.Crm.TrialRegistrationStatus;
import com.dat.ai_receptionist_web.error.ApiException;
import com.dat.ai_receptionist_web.error.code.CrmErrorCode;
import com.dat.ai_receptionist_web.mapper.Crm.LeadMapper;
import com.dat.ai_receptionist_web.repository.Core.PersonRepository;
import com.dat.ai_receptionist_web.repository.Crm.LeadRepository;
import com.dat.ai_receptionist_web.repository.Crm.TrialRegistrationRepository;
import com.dat.ai_receptionist_web.service.Notification.engine.NotificationEventCode;
import com.dat.ai_receptionist_web.service.Notification.engine.NotificationScheduleCoordinator;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class LeadLifecycleServiceTest {
    private final UUID tenantId = UUID.randomUUID();
    private final LeadRepository leadRepository = mock(LeadRepository.class);
    private final TrialRegistrationRepository trialRepository = mock(TrialRegistrationRepository.class);
    private final PersonRepository personRepository = mock(PersonRepository.class);
    private final LeadMapper leadMapper = mock(LeadMapper.class);
    private final NotificationScheduleCoordinator scheduler = mock(NotificationScheduleCoordinator.class);
    private final LeadLifecycleService service = new LeadLifecycleService(
            leadRepository, trialRepository, personRepository, leadMapper);

    @BeforeEach
    void setUp() {
        TenantContext.setTenantId(tenantId);
        ReflectionTestUtils.setField(service, "scheduleCoordinator", scheduler);
        when(leadRepository.save(any(Lead.class))).thenAnswer(inv -> inv.getArgument(0));
        when(leadMapper.toResponse(any(Lead.class))).thenReturn(mock(LeadDTO.Response.class));
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    private Lead stubLead(UUID leadId, LeadStatus status) {
        Lead lead = Lead.builder().leadId(leadId).status(status).build();
        lead.setTenantId(tenantId);
        when(leadRepository.findByTenantIdAndLeadIdForUpdate(tenantId, leadId)).thenReturn(Optional.of(lead));
        return lead;
    }

    @Test
    void confirmContactMovesNewToContactedSetsTimestampAndStopsScheduler() {
        UUID leadId = UUID.randomUUID();
        Lead lead = stubLead(leadId, LeadStatus.NEW);

        service.confirmContact(leadId);

        assertThat(lead.getStatus()).isEqualTo(LeadStatus.CONTACTED);
        assertThat(lead.getLastContactedAt()).isNotNull();
        verify(scheduler).stopReminder(NotificationEventCode.LEAD_FIRST_CONTACT_OVERDUE, leadId);
    }

    @Test
    void confirmContactDoesNotDowngradeHigherActiveStatus() {
        UUID leadId = UUID.randomUUID();
        Lead lead = stubLead(leadId, LeadStatus.TRIAL_BOOKED);

        service.confirmContact(leadId);

        assertThat(lead.getStatus()).isEqualTo(LeadStatus.TRIAL_BOOKED);
        assertThat(lead.getLastContactedAt()).isNotNull();
    }

    @Test
    void confirmContactRejectsLostOrConverted() {
        UUID lostId = UUID.randomUUID();
        stubLead(lostId, LeadStatus.LOST);
        assertThatThrownBy(() -> service.confirmContact(lostId))
                .isInstanceOf(ApiException.class)
                .extracting(e -> ((ApiException) e).getErrorCode())
                .isEqualTo(CrmErrorCode.LEAD_INVALID_TRANSITION);

        UUID convertedId = UUID.randomUUID();
        stubLead(convertedId, LeadStatus.CONVERTED);
        assertThatThrownBy(() -> service.confirmContact(convertedId))
                .isInstanceOf(ApiException.class);
    }

    @Test
    void trialSyncTransitionsNewToBookedAndAttendedAndHandlesCancel() {
        UUID leadId = UUID.randomUUID();
        Lead lead = stubLead(leadId, LeadStatus.NEW);

        when(trialRepository.existsByTenantIdAndLead_LeadIdAndStatus(tenantId, leadId, TrialRegistrationStatus.BOOKED))
                .thenReturn(true);
        service.syncFromTrialChange(tenantId, leadId);
        assertThat(lead.getStatus()).isEqualTo(LeadStatus.TRIAL_BOOKED);
        verify(scheduler).stopReminder(NotificationEventCode.LEAD_FIRST_CONTACT_OVERDUE, leadId);

        when(trialRepository.existsByTenantIdAndLead_LeadIdAndStatus(tenantId, leadId, TrialRegistrationStatus.ATTENDED))
                .thenReturn(true);
        service.syncFromTrialChange(tenantId, leadId);
        assertThat(lead.getStatus()).isEqualTo(LeadStatus.TRIAL_ATTENDED);

        // Booking another trial or cancelling booked ones keeps TRIAL_ATTENDED when ATTENDED exists
        when(trialRepository.existsByTenantIdAndLead_LeadIdAndStatus(tenantId, leadId, TrialRegistrationStatus.BOOKED))
                .thenReturn(false);
        service.syncFromTrialChange(tenantId, leadId);
        assertThat(lead.getStatus()).isEqualTo(LeadStatus.TRIAL_ATTENDED);

        // Reverting attendance (e.g. edited to NO_SHOW) falls back to CONTACTED if contactedAt exists, else NEW
        when(trialRepository.existsByTenantIdAndLead_LeadIdAndStatus(tenantId, leadId, TrialRegistrationStatus.ATTENDED))
                .thenReturn(false);
        lead.setLastContactedAt(LocalDateTime.now().minusHours(1));
        service.syncFromTrialChange(tenantId, leadId);
        assertThat(lead.getStatus()).isEqualTo(LeadStatus.CONTACTED);
    }

    @Test
    void trialSyncNeverModifiesConvertedOrLost() {
        UUID convertedId = UUID.randomUUID();
        Lead converted = stubLead(convertedId, LeadStatus.CONVERTED);
        service.syncFromTrialChange(tenantId, convertedId);
        assertThat(converted.getStatus()).isEqualTo(LeadStatus.CONVERTED);

        UUID lostId = UUID.randomUUID();
        Lead lost = stubLead(lostId, LeadStatus.LOST);
        service.syncFromTrialChange(tenantId, lostId);
        assertThat(lost.getStatus()).isEqualTo(LeadStatus.LOST);
        verify(leadRepository, never()).save(any());
    }

    @Test
    void reopenFollowsPriorityOrderAndBlocksConverted() {
        UUID leadId = UUID.randomUUID();
        Lead lead = stubLead(leadId, LeadStatus.LOST);

        when(trialRepository.existsByTenantIdAndLead_LeadIdAndStatus(tenantId, leadId, TrialRegistrationStatus.ATTENDED))
                .thenReturn(false);
        when(trialRepository.existsByTenantIdAndLead_LeadIdAndStatus(tenantId, leadId, TrialRegistrationStatus.BOOKED))
                .thenReturn(false);
        service.reopen(leadId);
        assertThat(lead.getStatus()).isEqualTo(LeadStatus.NEW);

        lead.setStatus(LeadStatus.LOST);
        lead.setLastContactedAt(LocalDateTime.now().minusDays(1));
        service.reopen(leadId);
        assertThat(lead.getStatus()).isEqualTo(LeadStatus.CONTACTED);

        lead.setStatus(LeadStatus.LOST);
        when(trialRepository.existsByTenantIdAndLead_LeadIdAndStatus(tenantId, leadId, TrialRegistrationStatus.BOOKED))
                .thenReturn(true);
        service.reopen(leadId);
        assertThat(lead.getStatus()).isEqualTo(LeadStatus.TRIAL_BOOKED);

        lead.setStatus(LeadStatus.LOST);
        when(trialRepository.existsByTenantIdAndLead_LeadIdAndStatus(tenantId, leadId, TrialRegistrationStatus.ATTENDED))
                .thenReturn(true);
        service.reopen(leadId);
        assertThat(lead.getStatus()).isEqualTo(LeadStatus.TRIAL_ATTENDED);

        lead.setStatus(LeadStatus.LOST);
        lead.setConvertedPerson(Person.builder().personId(UUID.randomUUID()).build());
        assertThatThrownBy(() -> service.reopen(leadId))
                .isInstanceOf(ApiException.class)
                .extracting(e -> ((ApiException) e).getErrorCode())
                .isEqualTo(CrmErrorCode.LEAD_INVALID_TRANSITION);
    }

    @Test
    void convertSetsServerTimestampAndRejectsLost() {
        UUID lostId = UUID.randomUUID();
        stubLead(lostId, LeadStatus.LOST);
        assertThatThrownBy(() -> service.convertToOfficial(lostId, null))
                .isInstanceOf(ApiException.class);

        UUID directId = UUID.randomUUID();
        Lead direct = stubLead(directId, LeadStatus.NEW);
        service.convertToOfficial(directId, null);
        assertThat(direct.getStatus()).isEqualTo(LeadStatus.CONVERTED);
        assertThat(direct.getConvertedAt()).isNotNull();
        verify(scheduler).stopReminder(NotificationEventCode.LEAD_FIRST_CONTACT_OVERDUE, directId);
        verify(scheduler).stopReminder(NotificationEventCode.LEAD_FOLLOW_UP_OVERDUE, directId);
    }
}
