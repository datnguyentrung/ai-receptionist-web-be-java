package com.dat.ai_receptionist_web.service.Marketing;

import com.dat.ai_receptionist_web.domain.Crm.Lead;
import com.dat.ai_receptionist_web.domain.Security.User;
import com.dat.ai_receptionist_web.domain.Marketing.*;
import com.dat.ai_receptionist_web.mapper.Marketing.MarketingReferralEventMapper;
import com.dat.ai_receptionist_web.repository.Marketing.*;
import com.dat.ai_receptionist_web.repository.Core.TenantRepository;
import com.dat.ai_receptionist_web.service.Core.TenantPathService;
import com.dat.ai_receptionist_web.service.Security.*;
import org.junit.jupiter.api.*;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.namedparam.*;
import org.springframework.transaction.support.TransactionTemplate;
import java.util.*;
import java.time.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
class MarketingReferralEventServiceTest {
    private final UUID tenant=UUID.randomUUID(),visitor=UUID.randomUUID(),visit=UUID.randomUUID(),referrer=UUID.randomUUID();
    private final MarketingAccessService access=mock(MarketingAccessService.class);
    private final MarketingReferralEventRepository events=mock(MarketingReferralEventRepository.class);
    private final NamedParameterJdbcTemplate jdbc=mock(NamedParameterJdbcTemplate.class);
    private final MarketingReferralTokenService tokens=new MarketingReferralTokenService(Base64.getEncoder().encodeToString(new byte[64]));
    private final MarketingReferralEventService service=new MarketingReferralEventService(events,mock(MarketingTeamMemberRepository.class),
    mock(MarketingTeamRepository.class),mock(MarketingReferralEventMapper.class),access,tokens,mock(TenantPathService.class),
    mock(TenantRepository.class),mock(AuthorizationService.class),mock(RateLimitingService.class),mock(TransactionTemplate.class),
    jdbc);
    private String token;
    @BeforeEach void setup()
    {
        when(access.tenant()).thenReturn(tenant);
        token=tokens.issue(new MarketingReferralTokenService.Journey(tenant,visitor,visit,Instant.now().plusSeconds(100).getEpochSecond(),
        referrer,null));
        var original=MarketingReferralEvent.builder().visitorId(visitor).visitId(visit).referrerUser(User.builder().userId(referrer).build()).build();
        when(events.findByTenantIdAndEventKey(tenant,"VISIT:"+visit)).thenReturn(Optional.of(original));
    }
    @Test void attributionIsPreparedBeforeInsertAndNeverChangesAssignedCounsellor()
    {
        var counsellor=User.builder().userId(UUID.randomUUID()).build();
        var lead=Lead.builder().assignedUser(counsellor).build();
        service.prepareLead(lead,token,null,null);
        assertThat(lead.getLeadId()).isNull();
        assertThat(lead.getReferredByUser().getUserId()).isEqualTo(referrer);
        assertThat(lead.getAssignedUser()).isSameAs(counsellor);
        verifyNoInteractions(jdbc);
    }
    @Test void journeySupportsTwoChildrenAndStableRetryKeys()
    {
        var first=Lead.builder().leadId(UUID.randomUUID()).referredByUser(User.builder().userId(referrer).build()).build();
        var second=Lead.builder().leadId(UUID.randomUUID()).referredByUser(first.getReferredByUser()).build();
        service.recordLead(first,token);
        service.recordLead(first,token);
        service.recordLead(second,token);
        var params=ArgumentCaptor.forClass(MapSqlParameterSource.class);
        verify(jdbc,times(3)).update(contains("ON CONFLICT(tenant_id,event_key) DO NOTHING"),params.capture());
        assertThat(params.getAllValues().get(0).getValue("key")).isEqualTo(params.getAllValues().get(1).getValue("key")).isNotEqualTo(params.getAllValues().get(2).getValue("key"));
    }
    @Test void crossTenantCapabilityCannotAttributeLead()
    {
        when(access.tenant()).thenReturn(UUID.randomUUID());
        assertThatThrownBy(()->service.prepareLead(new Lead(),token,null,null)).isInstanceOf(com.dat.ai_receptionist_web.error.ApiException.class);
        verifyNoInteractions(jdbc);
    }
    @Test void clientCannotOverrideJourneyReferrer()
    {
        assertThatThrownBy(()->service.prepareLead(new Lead(),token,UUID.randomUUID(),null)).isInstanceOf(com.dat.ai_receptionist_web.error.ApiException.class);
    }
    @Test void untrustedClientCannotDeclareChatStarted()
    {
        assertThatThrownBy(()->service.chatStarted("club",token,"forged-secret")).isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
        verifyNoInteractions(jdbc);
    }
}
