package com.dat.ai_receptionist_web.repository.Iot;
import com.dat.ai_receptionist_web.domain.Iot.ManagedDevice;
import org.springframework.data.jpa.repository.*;
import java.time.LocalDateTime; import java.util.*;
public interface ManagedDeviceRepository extends JpaRepository<ManagedDevice, UUID> {
 Optional<ManagedDevice> findByDeviceCode(String deviceCode);
 List<ManagedDevice> findByDeviceCodeIn(Collection<String> deviceCodes);
 Optional<ManagedDevice> findByProvisioningPublicId(String provisioningPublicId);
 Optional<ManagedDevice> findByHardwareId(String hardwareId);
 List<ManagedDevice> findByFogGatewayId(UUID fogGatewayId);
 boolean existsByFogGatewayIdOrPairedKioskId(UUID fogGatewayId, UUID pairedKioskId);
 @Query("""
         select d from ManagedDevice d
          where d.lifecycleStatus = 'ACTIVE' and d.lastSeenAt < :cutoff
            and (d.fogGatewayId is null or exists (
                 select g.deviceId from ManagedDevice g
                  where g.deviceId = d.fogGatewayId and g.tenantId = d.tenantId and g.lastSeenAt >= :cutoff))
            and not exists (select e.deviceEventId from DeviceEvent e
                 where e.deviceId = d.deviceId and e.tenantId = d.tenantId
                   and e.eventKind = 'ALERT' and e.eventCode = 'DEVICE_OFFLINE'
                   and e.alertStatus in ('OPEN', 'ACKNOWLEDGED'))
         """)
 List<ManagedDevice> findNewOfflineAlertCandidates(LocalDateTime cutoff);
}
