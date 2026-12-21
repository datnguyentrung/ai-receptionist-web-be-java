package com.dat.ai_receptionist_web.service.Marketing;

import com.dat.ai_receptionist_web.dto.Marketing.MarketingAnalyticsDTO.Filter;
import com.dat.ai_receptionist_web.dto.Marketing.MarketingAnalyticsDTO.StaffProfile;
import com.dat.ai_receptionist_web.repository.Marketing.MarketingAnalyticsRepository;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import java.time.*;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
class MarketingAnalyticsPeriodTest {
    @Test void historicalKpiAnchorIsLastDayOfRequestedPeriod()
    {
        var repo=new MarketingAnalyticsRepository(mock(NamedParameterJdbcTemplate.class));
        var from=LocalDate.of(2025,1,1);
        var to=LocalDate.of(2025,2,1);
        var filter=new Filter(from,to,null,null,null,null,null,null,false,null,null);
        var params=repo.params(UUID.randomUUID(),from,to,filter);
        assertThat(params.getValue("anchor")).isEqualTo(to.minusDays(1));
        assertThat(params.getValue("from")).isEqualTo(from.atStartOfDay());
        assertThat(params.getValue("to")).isEqualTo(to.atStartOfDay());
    }
    @Test void currentMonthKpiAnchorUsesToday()
    {
        var repo=new MarketingAnalyticsRepository(mock(NamedParameterJdbcTemplate.class));
        var from=LocalDate.now().withDayOfMonth(1);
        var to=from.plusMonths(1);
        assertThat(repo.params(UUID.randomUUID(),from,to,new Filter(from,to,null,null,null,null,null,null,false,null,null)).getValue("anchor")).isEqualTo(LocalDate.now());
    }

    @Test void staffReportDoesNotRecomputeCurrentKpiOrTrend() {
        var repository = mock(MarketingAnalyticsRepository.class);
        var access = mock(MarketingAccessService.class);
        var targets = mock(MarketingTargetService.class);
        var service = new MarketingAnalyticsService(repository, access, targets, null, null);
        var user = UUID.randomUUID();
        var from = LocalDate.of(2025, 1, 1);
        var to = from.plusMonths(1);

        var report = service.staffReport(user, from, to);

        assertThat(report.fromDate()).isEqualTo(from);
        assertThat(report.toDate()).isEqualTo(to);
        verify(access).requireAnalyticsScope(null, user);
        verify(access).historicalUser(user);
        verify(repository, never()).staffMonths(any());
        verifyNoInteractions(targets);
    }

    @Test void staffCurrentKeepsPeerDataWithinRosterScope() {
        var repository = mock(MarketingAnalyticsRepository.class);
        var access = mock(MarketingAccessService.class);
        var targets = mock(MarketingTargetService.class);
        var service = new MarketingAnalyticsService(repository, access, targets, null, null);
        var tenant = UUID.randomUUID();
        var user = UUID.randomUUID();
        var viewer = UUID.randomUUID();
        var profile = new StaffProfile("Nhân sự A", List.of("Nhóm A"));
        when(access.tenant()).thenReturn(tenant);
        when(access.actor()).thenReturn(viewer);
        when(repository.staffProfile(tenant, user, viewer, false, true, false)).thenReturn(profile);

        assertThatThrownBy(() -> service.staffCurrent(user, true, false))
                .isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
        var roster = service.staffCurrent(user, true, true);
        assertThat(roster.staff()).isEqualTo(profile);
        assertThat(roster.currentKpi()).isNull();
        assertThat(roster.monthlyTrend()).isNull();
        verify(access, never()).historicalUser(user);
        verifyNoInteractions(targets);
    }
}
