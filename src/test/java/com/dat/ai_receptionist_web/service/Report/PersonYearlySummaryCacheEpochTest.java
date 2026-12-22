package com.dat.ai_receptionist_web.service.Report;

import com.dat.ai_receptionist_web.cache.CacheDomain;
import com.dat.ai_receptionist_web.cache.CachedLoader;
import com.dat.ai_receptionist_web.cache.TenantCacheEpoch;
import com.dat.ai_receptionist_web.context.TenantContext;
import com.dat.ai_receptionist_web.repository.Training.SessionAttendanceRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.UUID;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class PersonYearlySummaryCacheEpochTest {
    @AfterEach
    void clear() {
        TenantContext.clear();
    }

    @SuppressWarnings("unchecked")
    @Test
    void yearlySummaryEpochIncludesAttendanceDomain() {
        UUID tenantId = UUID.randomUUID();
        TenantContext.setTenantId(tenantId);
        CachedLoader loader = mock(CachedLoader.class);
        TenantCacheEpoch epoch = mock(TenantCacheEpoch.class);
        PersonYearlySummaryService service = new PersonYearlySummaryService(mock(SessionAttendanceRepository.class));
        ReflectionTestUtils.setField(service, "cachedLoader", loader);
        ReflectionTestUtils.setField(service, "cacheEpoch", epoch);

        service.yearlySummary(UUID.randomUUID(), 2026);

        ArgumentCaptor<Supplier<String>> supplier = ArgumentCaptor.forClass(Supplier.class);
        verify(loader).load(any(String[].class), any(String.class), supplier.capture(), any(String.class),
                any(Supplier.class), eq(com.dat.ai_receptionist_web.dto.Report.YearlySummaryDTO.Response.class));
        supplier.getValue().get();
        verify(epoch).compositeEpoch(tenantId, CacheDomain.SESSION, CacheDomain.ENROLLMENT, CacheDomain.ATTENDANCE);
        assertThat(CacheDomain.ATTENDANCE.key()).isEqualTo("attendance");
    }
}
