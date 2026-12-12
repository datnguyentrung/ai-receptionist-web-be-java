package com.dat.ai_receptionist_web.service.Notification.engine;

public class NotificationTemplateException extends RuntimeException {
    public NotificationTemplateException(String message) {
        super(message);
    }

    public NotificationTemplateException(String message, Throwable cause) {
        super(message, cause);
    }
}
