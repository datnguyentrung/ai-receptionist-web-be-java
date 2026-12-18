package com.dat.ai_receptionist_web.service.Core;

import com.dat.ai_receptionist_web.domain.Core.Position;
import com.dat.ai_receptionist_web.repository.Core.PositionRepository;
import org.junit.jupiter.api.Test;

import java.util.List;
import static org.mockito.ArgumentMatchers.anyCollection;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@org.junit.jupiter.api.extension.ExtendWith(com.dat.ai_receptionist_web.testing.TenantTestExtension.class)
class SystemPositionSynchronizerTest {
    private final PositionRepository positionRepository = mock(PositionRepository.class);
    private final SystemPositionSynchronizer synchronizer = new SystemPositionSynchronizer(positionRepository);

    @Test
    void createsSystemPositionsWhenMissing() {
        when(positionRepository.findByUpperCodes(anyCollection())).thenReturn(List.of());

        int createdCount = synchronizer.syncSystemPositions();

        assertThat(createdCount).isEqualTo(3);
        verify(positionRepository).upsertSystemPosition(
                org.mockito.ArgumentMatchers.eq(SystemPositionSynchronizer.STUDENT_POSITION_ID),
                org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.eq("STUDENT"),
                org.mockito.ArgumentMatchers.eq("Học viên"),
                org.mockito.ArgumentMatchers.eq("Student business position"));
        verify(positionRepository).upsertSystemPosition(
                org.mockito.ArgumentMatchers.eq(SystemPositionSynchronizer.SYSTEM_ADMIN_POSITION_ID),
                org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.eq("SYSTEM_ADMIN"),
                org.mockito.ArgumentMatchers.eq("Quản trị viên Hệ thống"),
                org.mockito.ArgumentMatchers.eq("System administrator business position"));
        verify(positionRepository).upsertSystemPosition(
                org.mockito.ArgumentMatchers.eq(SystemPositionSynchronizer.SUPER_ADMIN_POSITION_ID),
                org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.eq("SUPER_ADMIN"),
                org.mockito.ArgumentMatchers.eq("Siêu quản trị viên"),
                org.mockito.ArgumentMatchers.eq("Super administrator business position"));
    }

    @Test
    void upsertsExistingSystemPositions() {
        when(positionRepository.findByUpperCodes(anyCollection())).thenReturn(List.of(
                Position.builder().code("STUDENT").build(),
                Position.builder().code("SYSTEM_ADMIN").build(),
                Position.builder().code("SUPER_ADMIN").build()));

        int createdCount = synchronizer.syncSystemPositions();

        assertThat(createdCount).isZero();
        verify(positionRepository).upsertSystemPosition(
                org.mockito.ArgumentMatchers.eq(SystemPositionSynchronizer.STUDENT_POSITION_ID),
                org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.eq("STUDENT"),
                org.mockito.ArgumentMatchers.eq("Học viên"),
                org.mockito.ArgumentMatchers.eq("Student business position"));
    }
}
