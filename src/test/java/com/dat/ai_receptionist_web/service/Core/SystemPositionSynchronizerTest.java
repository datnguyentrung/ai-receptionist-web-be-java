package com.dat.ai_receptionist_web.service.Core;

import com.dat.ai_receptionist_web.domain.Core.Position;
import com.dat.ai_receptionist_web.repository.Core.PositionRepository;
import org.junit.jupiter.api.Test;

import java.util.Optional;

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
        when(positionRepository.findByCodeIgnoreCase("STUDENT")).thenReturn(Optional.empty());
        when(positionRepository.findByCodeIgnoreCase("SYSTEM_ADMIN")).thenReturn(Optional.empty());
        when(positionRepository.findByCodeIgnoreCase("SUPER_ADMIN")).thenReturn(Optional.empty());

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
        when(positionRepository.findByCodeIgnoreCase("STUDENT"))
                .thenReturn(Optional.of(mock(Position.class)));
        when(positionRepository.findByCodeIgnoreCase("SYSTEM_ADMIN"))
                .thenReturn(Optional.of(mock(Position.class)));
        when(positionRepository.findByCodeIgnoreCase("SUPER_ADMIN"))
                .thenReturn(Optional.of(mock(Position.class)));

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
