package com.dat.ai_receptionist_web.service.Crm;

import com.dat.ai_receptionist_web.domain.Core.Person;
import com.dat.ai_receptionist_web.domain.Crm.Lead;
import com.dat.ai_receptionist_web.domain.Security.User;
import com.dat.ai_receptionist_web.dto.Crm.LeadDTO;
import com.dat.ai_receptionist_web.enums.Crm.LeadStatus;
import com.dat.ai_receptionist_web.error.ApiException;
import com.dat.ai_receptionist_web.error.code.CrmErrorCode;
import com.dat.ai_receptionist_web.mapper.Crm.LeadMapper;
import com.dat.ai_receptionist_web.repository.Core.PersonRepository;
import com.dat.ai_receptionist_web.repository.Crm.LeadRepository;
import com.dat.ai_receptionist_web.repository.Crm.TrialRegistrationRepository;
import com.dat.ai_receptionist_web.repository.Core.TenantMembershipRepository;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.LocalDate;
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

class LeadServiceTest {
    private final UUID tenantId=UUID.randomUUID();
    @org.junit.jupiter.api.BeforeEach void tenant(){com.dat.ai_receptionist_web.context.TenantContext.setTenantId(tenantId);}
    @org.junit.jupiter.api.AfterEach void clear(){com.dat.ai_receptionist_web.context.TenantContext.clear();}
    private final LeadRepository repository = mock(LeadRepository.class);
    private final TrialRegistrationRepository trialRegistrations =
            mock(TrialRegistrationRepository.class);
    private final TenantMembershipRepository users = mock(TenantMembershipRepository.class);
    private final PersonRepository people = mock(PersonRepository.class);
    private final LeadMapper mapper = mock(LeadMapper.class);
    private final LeadService service = new LeadService(
            repository, trialRegistrations, users, people, mapper, mock(com.dat.ai_receptionist_web.service.Marketing.MarketingReferralEventService.class));

    @Test
    void createsLeadAndResolvesOptionalRelations() {
        UUID userId = UUID.randomUUID();
        UUID personId = UUID.randomUUID();
        User user = User.builder().userId(userId).status(com.dat.ai_receptionist_web.enums.Security.UserStatus.ACTIVE).build();
        Person person = Person.builder().personId(personId).build();
        LeadDTO.Response response = mock(LeadDTO.Response.class);
        LeadDTO.CreateRequest request = new LeadDTO.CreateRequest(
                "Nguyen Van A", "0901234567", "a@example.com", LocalDate.of(2000, 1, 1),
                LeadStatus.NEW, userId, null, LocalDateTime.now().plusDays(1), null,
                "Can goi lai", personId, null, null, null, null, null, null);

        var membership=new com.dat.ai_receptionist_web.domain.Core.TenantMembership();membership.setUser(user);membership.setStatus(com.dat.ai_receptionist_web.enums.Core.TenantMembershipStatus.ACTIVE);
        when(users.findByTenantIdAndUser_UserId(tenantId,userId)).thenReturn(Optional.of(membership));
        when(people.findByTenantIdAndPersonId(tenantId,personId)).thenReturn(Optional.of(person));
        when(repository.save(any(Lead.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(mapper.toResponse(any(Lead.class))).thenReturn(response);

        assertThat(service.create(request)).isSameAs(response);

        ArgumentCaptor<Lead> captor = ArgumentCaptor.forClass(Lead.class);
        verify(repository).save(captor.capture());
        assertThat(captor.getValue().getAssignedUser()).isSameAs(user);
        assertThat(captor.getValue().getConvertedPerson()).isSameAs(person);
        assertThat(captor.getValue().getIntakeChannel()).isEqualTo(com.dat.ai_receptionist_web.enums.Crm.LeadIntakeChannel.STAFF_APP);
        assertThat(captor.getValue().getTbotConversationId()).isNull();
    }

    private final LocalDate dob=LocalDate.of(2015,1,1);
    private Lead existing(String name, String phone) {
        Lead lead=Lead.builder().leadId(UUID.randomUUID()).fullName(name).phoneNumber(phone).birthDate(dob)
            .intakeChannel(com.dat.ai_receptionist_web.enums.Crm.LeadIntakeChannel.STAFF_APP).build();
        when(repository.findByTenantIdAndBirthDateOrderByCreatedAtAscLeadIdAsc(tenantId,dob)).thenReturn(java.util.List.of(lead));
        return lead;
    }

    @Test void tbotRetryReusesExistingLeadWithoutChangingOriginalAttribution() {
        Lead lead=existing("Nguyen  Van A", "+84 901 234 567");
        var response=mock(LeadDTO.Response.class);
        when(mapper.toResponse(lead)).thenReturn(response);
        var request=new LeadDTO.TbotCreateRequest(" nguyen van a ","0901234567",null,dob,null,null,null,null);
        assertThat(service.createFromTbot(request)).isSameAs(response);
        verify(repository,never()).save(any());
        assertThat(lead.getIntakeChannel()).isEqualTo(com.dat.ai_receptionist_web.enums.Crm.LeadIntakeChannel.STAFF_APP);
        assertThat(lead.getTbotConversationId()).isNull();
    }

    @Test void staffCannotCreateDuplicateOfTbotLead() {
        Lead lead=existing("Nguyen Van A","0901234567");
        lead.setIntakeChannel(com.dat.ai_receptionist_web.enums.Crm.LeadIntakeChannel.TBOT);
        var request=new LeadDTO.CreateRequest("Nguyen Van A","0901234567",null,dob,LeadStatus.NEW,null,null,null,null,null,null,null,null,null,null,null,null);
        assertThatThrownBy(()->service.create(request)).isInstanceOf(ApiException.class)
            .satisfies(e->assertThat(((ApiException)e).getErrorCode()).isEqualTo(CrmErrorCode.LEAD_DUPLICATE));
        verify(repository,never()).save(any());
    }

    @Test void sharedParentPhoneDoesNotMergeSiblingsAndNewTbotLeadHasServerOwnedChannel() {
        existing("Nguyen Van A","0901234567");
        var request=new LeadDTO.TbotCreateRequest("Nguyen Van B","0901234567",null,dob,null,null,null,null);
        service.createFromTbot(request);
        ArgumentCaptor<Lead> captor=ArgumentCaptor.forClass(Lead.class);
        verify(repository).save(captor.capture());
        assertThat(captor.getValue().getIntakeChannel()).isEqualTo(com.dat.ai_receptionist_web.enums.Crm.LeadIntakeChannel.TBOT);
        assertThat(captor.getValue().getTbotConversationId()).isNull();
        verify(repository).acquireIntakeLock(LeadIdentity.lockKey(tenantId,"0901234567",dob));
    }

    @Test void convertingOrTakingOverLeadRetainsInitialChannel() {
        Lead lead=Lead.builder().leadId(UUID.randomUUID()).intakeChannel(com.dat.ai_receptionist_web.enums.Crm.LeadIntakeChannel.TBOT).build();
        when(repository.findByTenantIdAndLeadId(tenantId,lead.getLeadId())).thenReturn(Optional.of(lead));
        service.update(lead.getLeadId(),new LeadDTO.UpdateRequest("Nguyen Van A","0901234567",null,dob,LeadStatus.CONVERTED,null,null,null,null,null,null,null,null,null,null));
        assertThat(lead.getIntakeChannel()).isEqualTo(com.dat.ai_receptionist_web.enums.Crm.LeadIntakeChannel.TBOT);
        verify(repository).save(lead);
    }

    @Test void actualMapperPreservesInitialChannelAndMarketingAttributionOnConversion() {
        var actual=org.mapstruct.factory.Mappers.getMapper(LeadMapper.class);
        var referrer=User.builder().userId(UUID.randomUUID()).build();
        for(var channel:java.util.Arrays.asList(null,com.dat.ai_receptionist_web.enums.Crm.LeadIntakeChannel.TBOT,
            com.dat.ai_receptionist_web.enums.Crm.LeadIntakeChannel.STAFF_APP)) {
            var lead=Lead.builder().status(LeadStatus.NEW).intakeChannel(channel).referredByUser(referrer)
                .acquisitionSource(com.dat.ai_receptionist_web.enums.Crm.LeadAcquisitionSource.FACEBOOK).build();
            actual.updateEntity(new LeadDTO.UpdateRequest("A","0901234567",null,dob,LeadStatus.CONVERTED,null,null,null,null,null,null,null,null,null,null),lead);
            assertThat(lead.getStatus()).isEqualTo(LeadStatus.NEW);
            assertThat(lead.getIntakeChannel()).isEqualTo(channel);
            assertThat(lead.getReferredByUser()).isSameAs(referrer);
            assertThat(lead.getAcquisitionSource()).isEqualTo(com.dat.ai_receptionist_web.enums.Crm.LeadAcquisitionSource.FACEBOOK);
            assertThat(actual.toResponse(lead).intakeChannel()).isEqualTo(channel);
            assertThat(actual.toSimpleResponse(lead).tbotConversationId()).isNull();
        }
    }

    @Test
    void blocksDeletingLeadThatHasTrialRegistrations() {
        UUID leadId = UUID.randomUUID();
        Lead lead = Lead.builder().leadId(leadId).build();
        when(repository.findByTenantIdAndLeadId(tenantId,leadId)).thenReturn(Optional.of(lead));
        when(trialRegistrations.existsByLead_LeadId(leadId)).thenReturn(true);

        assertThatThrownBy(() -> service.delete(leadId))
                .isInstanceOf(ApiException.class)
                .satisfies(error -> assertThat(((ApiException) error).getErrorCode())
                        .isEqualTo(CrmErrorCode.LEAD_IN_USE));
        verify(repository, never()).delete(any(Lead.class));
    }

    @Test
    void assignsAndUnassignsLeadAssignee() {
        UUID leadId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        UUID personId = UUID.randomUUID();
        Lead lead = Lead.builder().leadId(leadId).build();
        User user = User.builder()
                .userId(userId)
                .status(com.dat.ai_receptionist_web.enums.Security.UserStatus.ACTIVE)
                .build();
        Person person = Person.builder().personId(personId).fullName("Coach Minh").build();
        var membership = new com.dat.ai_receptionist_web.domain.Core.TenantMembership();
        membership.setUser(user);
        membership.setStatus(com.dat.ai_receptionist_web.enums.Core.TenantMembershipStatus.ACTIVE);
        LeadDTO.Response response = mock(LeadDTO.Response.class);

        when(repository.findByTenantIdAndLeadId(tenantId, leadId)).thenReturn(Optional.of(lead));
        when(users.findByTenantIdAndUser_UserId(tenantId, userId)).thenReturn(Optional.of(membership));
        when(people.findByTenantIdAndPersonId(tenantId, personId)).thenReturn(Optional.of(person));
        when(repository.save(lead)).thenReturn(lead);
        when(mapper.toResponse(lead)).thenReturn(response);

        assertThat(service.assign(leadId, userId, personId)).isSameAs(response);
        assertThat(lead.getAssignedUser()).isSameAs(user);
        assertThat(lead.getAssignedPerson()).isSameAs(person);

        assertThat(service.assign(leadId, null, null)).isSameAs(response);
        assertThat(lead.getAssignedUser()).isNull();
        assertThat(lead.getAssignedPerson()).isNull();
    }
}
