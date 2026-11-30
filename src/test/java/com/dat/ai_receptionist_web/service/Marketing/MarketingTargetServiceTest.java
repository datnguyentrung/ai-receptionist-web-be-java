package com.dat.ai_receptionist_web.service.Marketing;

import org.junit.jupiter.api.*;
import com.dat.ai_receptionist_web.dto.Marketing.MarketingTargetDTO;
import com.dat.ai_receptionist_web.enums.Marketing.*;
import com.dat.ai_receptionist_web.mapper.Marketing.MarketingTargetMapper;
import com.dat.ai_receptionist_web.repository.Marketing.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.data.jpa.domain.Specification;
import java.time.*;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
class MarketingTargetServiceTest {
    private final MarketingTargetRepository repository=mock(MarketingTargetRepository.class);
    private final MarketingAccessService access=mock(MarketingAccessService.class);
    private final MarketingTargetService service=new MarketingTargetService(repository,mock(MarketingTargetMapper.class),
    mock(MarketingAnalyticsRepository.class),access,mock(JdbcTemplate.class));
    private MarketingTargetDTO.CreateRequest request(MarketingTargetScope scope,UUID team,UUID user,MarketingTargetPeriod period,
    LocalDate from,LocalDate to) {
        return new MarketingTargetDTO.CreateRequest(scope,team,user,MarketingTargetType.CONTENT_PUBLISHED,period,from,to,
        10);
    }
    @BeforeEach void setup()
    {
        when(access.tenant()).thenReturn(UUID.randomUUID());
        when(access.<com.dat.ai_receptionist_web.domain.Marketing.MarketingTarget>scoped()).thenReturn((r,q,b)->b.conjunction());
    }
    @Test void tenantTargetCannotHaveUser()
    {
        assertThatThrownBy(()->service.create(request(MarketingTargetScope.TENANT,null,UUID.randomUUID(),MarketingTargetPeriod.CUSTOM,
        LocalDate.now(),LocalDate.now().plusDays(7)))).isInstanceOf(com.dat.ai_receptionist_web.error.ApiException.class);
    }
    @Test void teamTargetRequiresTeam()
    {
        assertThatThrownBy(()->service.create(request(MarketingTargetScope.TEAM,null,null,MarketingTargetPeriod.CUSTOM,LocalDate.now(),
        LocalDate.now().plusDays(7)))).isInstanceOf(com.dat.ai_receptionist_web.error.ApiException.class);
    }
    @Test void calendarWeekMustStartMonday()
    {
        assertThatThrownBy(()->service.create(request(MarketingTargetScope.USER_DEFAULT,null,null,MarketingTargetPeriod.WEEKLY,
        LocalDate.of(2026,12,1),LocalDate.of(2026,12,8)))).isInstanceOf(com.dat.ai_receptionist_web.error.ApiException.class);
    }
    @Test void overlapRejectedBeforeSave()
    {
        when(repository.exists(org.mockito.ArgumentMatchers.<Specification<com.dat.ai_receptionist_web.domain.Marketing.MarketingTarget>>any())).thenReturn(true);
        assertThatThrownBy(()->service.create(request(MarketingTargetScope.TENANT,null,null,MarketingTargetPeriod.MONTHLY,
        LocalDate.of(2026,12,1),LocalDate.of(2027,1,1)))).isInstanceOf(com.dat.ai_receptionist_web.error.ApiException.class);
        verify(repository,never()).save(any());
    }
}
