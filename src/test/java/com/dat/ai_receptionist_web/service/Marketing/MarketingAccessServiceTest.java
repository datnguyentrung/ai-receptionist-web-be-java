package com.dat.ai_receptionist_web.service.Marketing;

import com.dat.ai_receptionist_web.context.TenantContext;
import com.dat.ai_receptionist_web.domain.Core.TenantMembership;
import com.dat.ai_receptionist_web.domain.Security.User;
import com.dat.ai_receptionist_web.enums.Core.TenantMembershipStatus;
import com.dat.ai_receptionist_web.enums.Security.UserStatus;
import com.dat.ai_receptionist_web.repository.Core.TenantMembershipRepository;
import com.dat.ai_receptionist_web.repository.Marketing.*;
import com.dat.ai_receptionist_web.service.Security.access.*;
import org.junit.jupiter.api.*;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
class MarketingAccessServiceTest {
    private final UUID tenant=UUID.randomUUID(),actor=UUID.randomUUID();
    private final TenantMembershipRepository memberships=mock(TenantMembershipRepository.class);
    private final CurrentAccessContextResolver contexts=mock(CurrentAccessContextResolver.class);
    private final MarketingTeamMemberRepository members=mock(MarketingTeamMemberRepository.class);
    private final MarketingContentRepository contents=mock(MarketingContentRepository.class);
    private final MarketingAccessService service=new MarketingAccessService(memberships,contexts,members,mock(MarketingContentContributorRepository.class),
    mock(MarketingTeamRepository.class),contents,mock(com.dat.ai_receptionist_web.repository.Core.UserPersonRepository.class));
    @BeforeEach void setup()
    {
        TenantContext.setTenantId(tenant);
        when(contexts.current()).thenReturn(new AccessContext(actor,null,null,null,Set.of(),Set.of()));
    }
    @AfterEach void clear()
    {
        TenantContext.clear();
    }
    @Test void unauthorizedTeamIsForbidden()
    {
        assertThatThrownBy(()->service.requireTeam(UUID.randomUUID())).isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
    }
    @Test void ordinaryUserCannotRequestTenantWideAnalytics()
    {
        assertThatThrownBy(()->service.requireAnalyticsScope(null,null)).isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
        service.requireAnalyticsScope(null,actor);
    }
    @Test void contentLookupAlwaysIncludesCurrentTenant()
    {
        UUID content=UUID.randomUUID();
        when(contents.findByTenantIdAndMarketingContentId(tenant,content)).thenReturn(Optional.empty());
        assertThatThrownBy(()->service.content(content)).isInstanceOf(com.dat.ai_receptionist_web.error.ApiException.class);
        verify(contents).findByTenantIdAndMarketingContentId(tenant,content);
    }
    @Test void activeMembershipDoesNotBypassLockedAccount()
    {
        var m=new TenantMembership();
        m.setStatus(TenantMembershipStatus.ACTIVE);
        m.setUser(User.builder().userId(actor).status(UserStatus.DISABLED).build());
        when(memberships.findByTenantIdAndUser_UserId(tenant,actor)).thenReturn(Optional.of(m));
        assertThatThrownBy(()->service.user(actor)).isInstanceOf(com.dat.ai_receptionist_web.error.ApiException.class);
    }
}
