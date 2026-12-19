package com.dat.ai_receptionist_web.service.Marketing;

import com.dat.ai_receptionist_web.dto.Marketing.MarketingAnalyticsDTO.Filter;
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
}
