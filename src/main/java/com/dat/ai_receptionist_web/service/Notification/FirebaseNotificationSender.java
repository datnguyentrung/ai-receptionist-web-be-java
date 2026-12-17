package com.dat.ai_receptionist_web.service.Notification;
import com.google.firebase.messaging.*;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import java.util.*;
@Slf4j
@Service
public class FirebaseNotificationSender {
    private final FirebaseMessaging firebaseMessaging;
    /**
     * Tác dụng: Thực hiện logic FirebaseNotificationSender của lớp hiện tại.
     * Input: Nhận ObjectProvider<FirebaseMessaging> provider từ caller hoặc request.
     * Output: Khởi tạo instance của lớp với các phụ thuộc đầu vào.
     */
    public FirebaseNotificationSender(ObjectProvider<FirebaseMessaging> provider) {
        this.firebaseMessaging = provider.getIfAvailable();
    }
    /**
     * Tác dụng: Thực hiện logic send của lớp hiện tại.
     * Input: Nhận Set<String> tokens, String title, String body, String payload từ caller hoặc request.
     * Output: Trả về true/false thể hiện kết quả kiểm tra hoặc xử lý.
     */
    public boolean send(Set<String> tokens, String title, String body, String payload,
                        UUID notificationRecipientId, UUID notificationId, UUID contextPersonId) {
        if (tokens.isEmpty()) {
            log.warn("[NOTIFICATION_TRACE] FCM skipped notificationId={} recipientId={} because no token is registered",
                    notificationId, notificationRecipientId);
            return false;
        }
        if (firebaseMessaging == null) {
            log.error("[NOTIFICATION_TRACE] FCM skipped notificationId={} recipientId={} because Firebase is not configured",
                    notificationId, notificationRecipientId);
            return false;
        }
        try {
            MulticastMessage.Builder message = MulticastMessage.builder().addAllTokens(tokens)
                    .setNotification(Notification.builder()
                            .setTitle(title)
                            .setBody(body)
                            .build())
                    .putData("title", title).putData("body", body)
                    .putData("notificationRecipientId", notificationRecipientId.toString())
                    .putData("notificationId", notificationId.toString());
            if (contextPersonId != null) message.putData("contextPersonId", contextPersonId.toString());
            if (payload != null) message.putData("payload", payload);
            BatchResponse response = firebaseMessaging.sendEachForMulticast(message.build());
            log.info("[NOTIFICATION_TRACE] FCM response notificationId={} recipientId={} successCount={} failureCount={}",
                    notificationId, notificationRecipientId, response.getSuccessCount(), response.getFailureCount());
            return response.getSuccessCount() > 0;
        } catch (FirebaseMessagingException exception) {
            log.error("FCM delivery failed for {} tokens", tokens.size(), exception);
            return false;
        }
    }

    /** Kết quả phân loại của một lần đẩy announcement tới toàn bộ thiết bị của một tài khoản. */
    public record PushResult(int accepted, int transientFailures, int permanentFailures,
                             Set<String> invalidTokens, boolean configError) {
        public static PushResult notConfigured() {
            return new PushResult(0, 0, 0, Set.of(), true);
        }
    }

    /**
     * Gửi announcement (gom theo tài khoản, chia lô theo giới hạn 500 token của FCM) và phân loại lỗi từng token.
     * FCM chấp nhận request ≠ thiết bị đã hiển thị; không bảo đảm exactly-once.
     */
    public PushResult sendAnnouncement(Set<String> tokens, String title, String body, Map<String, String> data) {
        if (firebaseMessaging == null) {
            return PushResult.notConfigured();
        }
        int accepted = 0;
        int transientFailures = 0;
        int permanent = 0;
        boolean config = false;
        Set<String> invalid = new LinkedHashSet<>();
        List<String> all = new ArrayList<>(tokens);
        for (int i = 0; i < all.size(); i += 500) {
            List<String> chunk = all.subList(i, Math.min(all.size(), i + 500));
            MulticastMessage message = MulticastMessage.builder().addAllTokens(chunk)
                    .setNotification(Notification.builder().setTitle(title).setBody(body).build())
                    .putAllData(data).build();
            try {
                BatchResponse response = firebaseMessaging.sendEachForMulticast(message);
                List<SendResponse> responses = response.getResponses();
                for (int j = 0; j < responses.size(); j++) {
                    SendResponse item = responses.get(j);
                    if (item.isSuccessful()) {
                        accepted++;
                        continue;
                    }
                    MessagingErrorCode code = item.getException() == null ? null : item.getException().getMessagingErrorCode();
                    if (code == MessagingErrorCode.UNREGISTERED || code == MessagingErrorCode.SENDER_ID_MISMATCH) {
                        invalid.add(chunk.get(j));
                        permanent++;
                    } else if (code == MessagingErrorCode.INVALID_ARGUMENT) {
                        permanent++;
                    } else if (code == MessagingErrorCode.THIRD_PARTY_AUTH_ERROR) {
                        config = true;
                    } else {
                        transientFailures++;
                    }
                }
            } catch (RuntimeException | FirebaseMessagingException exception) {
                log.warn("[NOTIFICATION_TRACE] FCM announcement batch failed tokens={} errorType={}",
                        chunk.size(), exception.getClass().getSimpleName());
                transientFailures += chunk.size();
            }
        }
        return new PushResult(accepted, transientFailures, permanent, invalid, config && accepted == 0);
    }

    public boolean sendPasswordResetCode(Set<String> tokens, String code) {
        if (tokens.isEmpty() || firebaseMessaging == null) return false;
        try {
            MulticastMessage message = MulticastMessage.builder().addAllTokens(tokens)
                    .setNotification(Notification.builder()
                            .setTitle("Mã đặt lại mật khẩu")
                            .setBody("Mã OTP của bạn: " + code + ". Có hiệu lực trong 5 phút.")
                            .build())
                    .putData("type", "PASSWORD_RESET_CODE")
                    .putData("code", code)
                    .build();
            return firebaseMessaging.sendEachForMulticast(message).getSuccessCount() > 0;
        } catch (FirebaseMessagingException exception) {
            log.error("Password reset FCM delivery failed for {} tokens", tokens.size(), exception);
            return false;
        }
    }
}


