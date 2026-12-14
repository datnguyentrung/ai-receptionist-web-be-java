package com.dat.ai_receptionist_web.service.Notification.engine.command;

import com.dat.ai_receptionist_web.domain.Iot.DeviceEvent;
import com.dat.ai_receptionist_web.domain.Iot.ManagedDevice;
import com.dat.ai_receptionist_web.service.Notification.engine.NotificationCommand;
import com.dat.ai_receptionist_web.service.Notification.engine.NotificationEventCode;
import com.dat.ai_receptionist_web.service.Notification.engine.NotificationRecipients;

import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

public record DeviceAlertCommand(
        UUID deviceEventId,
        String deviceCode,
        String deviceDisplayName,
        String message
) implements NotificationCommand {

    private static final Set<String> ALERT_ROLES = Set.of("SUPER_ADMIN", "SYSTEM_ADMIN");

    public static DeviceAlertCommand of(ManagedDevice device, DeviceEvent event, String message) {
        Objects.requireNonNull(device, "device must not be null");
        Objects.requireNonNull(event, "event must not be null");
        return new DeviceAlertCommand(
                event.getDeviceEventId(),
                device.getDeviceCode(),
                device.getDisplayName(),
                message != null ? message : ""
        );
    }

    @Override
    public NotificationEventCode eventCode() {
        return NotificationEventCode.DEVICE_ALERT;
    }

    @Override
    public String referenceId() {
        return deviceEventId.toString();
    }

    @Override
    public NotificationRecipients recipients() {
        return NotificationRecipients.roles(ALERT_ROLES);
    }

    @Override
    public Map<String, Object> variables() {
        return Map.of(
                "deviceDisplayName", deviceDisplayName,
                "message", message
        );
    }

    @Override
    public Map<String, Object> payloadFields() {
        return Map.of("deviceCode", deviceCode);
    }
}
