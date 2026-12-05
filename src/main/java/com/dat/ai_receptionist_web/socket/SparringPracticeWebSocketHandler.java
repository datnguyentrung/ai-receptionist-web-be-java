package com.dat.ai_receptionist_web.socket;

import com.dat.ai_receptionist_web.error.ApiException;
import com.dat.ai_receptionist_web.service.Security.ActivityFeatureAccess;
import com.dat.ai_receptionist_web.service.Sparring.SparringPracticeRoomRegistry;
import com.dat.ai_receptionist_web.service.Sparring.SparringSocketTicketService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.NonNull;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import org.springframework.web.util.UriComponentsBuilder;

import java.io.IOException;
import java.net.URI;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Handler phụ trách tầng truyền nhận dữ liệu WebSocket thuần của phòng luyện tập trọng tài.
 * <p>
 * Phân chia trách nhiệm:
 * - Handler: xác thực ticket sau khi kết nối được thiết lập, quản lý phiên kết nối,
 * tiếp nhận message, chuyển lệnh đến Registry và phát trạng thái đến các Client.
 * - Registry: quản lý trạng thái phòng, danh sách trọng tài, luật đồng thuận và điểm số.
 * <p>
 * Luồng tổng quát: Client lấy ticket qua REST -> mở WebSocket kèm ticket ->
 * Handler kiểm tra ticket và đăng ký session -> Client gửi lệnh -> Registry xử lý ->
 * Registry phát snapshot -> Handler broadcast snapshot cho các session trong phòng.
 * <p>
 * Không sử dụng STOMP hoặc message broker bên ngoài; danh sách session được lưu trong RAM
 * của tiến trình Server hiện tại. Handler không trực tiếp quyết định cộng điểm.
 */
@Component // Đăng ký Handler thành Spring Bean.
@RequiredArgsConstructor // Lombok sinh constructor để Spring inject các dependency final.
public class SparringPracticeWebSocketHandler extends TextWebSocketHandler {
    // Jackson: đọc JSON từ Client và chuyển dữ liệu phản hồi thành chuỗi JSON.
    private final ObjectMapper objectMapper;

    // Registry chứa trạng thái và toàn bộ quy tắc nghiệp vụ của phòng luyện tập.
    private final SparringPracticeRoomRegistry rooms;

    // Service cấp và kiểm tra socket ticket để xác định danh tính, phòng và vai trò.
    private final SparringSocketTicketService tickets;

    // Kiểm tra công tắc tính năng đối kháng có đang được bật hay không.
    private final ActivityFeatureAccess featureAccess;

    /**
     * Danh sách các kết nối WebSocket được phân nhóm theo mã phòng đấu.
     * Key: roomCode; Value: tập hợp các WebSocketSession của phòng đó.
     * Một người dùng có thể có nhiều session (ví dụ mở nhiều tab hoặc refresh trang).
     * ConcurrentHashMap và concurrent set cho phép nhiều thread thêm, xóa, đọc session.
     * Lưu ý: chúng không tự bảo đảm an toàn cho chuỗi thao tác nhiều bước hoặc việc
     * nhiều thread đồng thời gọi sendMessage trên cùng một WebSocketSession.
     * Đây chỉ là nơi quản lý kết nối, không phải nơi lưu điểm số của trận đấu.
     */
    private final ConcurrentHashMap<String, Set<WebSocketSession>> sessionsByRoom = new ConcurrentHashMap<>();

    /**
     * Đăng ký lắng nghe snapshot từ Registry sau khi Spring khởi tạo Bean.
     * Đây là listener nội bộ trong Server, không phải một kết nối WebSocket mới.
     * Nhờ listener này, cả lệnh từ Client lẫn thay đổi do Registry tự xử lý
     * (ví dụ scheduler) đều có thể được đồng bộ đến các Client trong phòng.
     */
    @PostConstruct
    void subscribe() {
        rooms.onSnapshot(snapshot -> {
            try {
                // Registry đã phát trạng thái; Handler chỉ chuyển tiếp đến đúng phòng.
                broadcast(
                        snapshot.roomCode(),
                        "snapshot",
                        snapshot
                );
            } catch (IOException ignored) {
                // Giữ nguyên hành vi: bỏ qua lỗi I/O khi broadcast, không retry hoặc ghi log.
                // Nếu một lần gửi ném IOException, các session phía sau có thể chưa được gửi.
            }
        });
    }

    /**
     * Spring gọi phương thức này khi quá trình bắt tay WebSocket đã thành công.
     * Với HTTP/1.1, thời điểm này là sau khi Server chấp nhận HTTP Upgrade (101).
     * Handler tiếp tục kiểm tra quyền truy cập ở tầng ứng dụng trước khi đăng ký session.
     *
     * @param session phiên WebSocket đại diện cho kết nối của một Client với Server
     * @throws IOException nếu thao tác gửi dữ liệu hoặc đóng kết nối gặp lỗi I/O
     */
    @Override
    public void afterConnectionEstablished(@NonNull WebSocketSession session) throws IOException {
        // Bước 1: Không cho sử dụng socket nếu tính năng sparring đang bị tắt.
        if (!featureAccess.isEnabled("sparring")) {
            // CloseStatus.POLICY_VIOLATION tương ứng mã đóng WebSocket 1008.
            session.close(CloseStatus.POLICY_VIOLATION);
            return;
        }
        try {
            // Bước 2: Lấy ticket từ query parameter ?ticket=... trong URI kết nối.
            // Service resolve ticket để lấy thông tin userId, roomCode, operator và roomType.
            SparringSocketTicketService.Ticket ticket = tickets.resolve(ticketFrom(session.getUri()));

            // Chỉ chấp nhận ticket của phòng luyện tập (practice) và phòng phải tồn tại.
            if (!"practice".equals(ticket.roomType()) || !rooms.exists(ticket.roomCode()))
                throw new IllegalArgumentException("Invalid practice ticket");

            // Bước 3: Gắn danh tính đã được xác thực vào attributes của session phía Server.
            // Các message sau không cần gửi lại userId, roomCode hoặc quyền operator.
            // Handler sẽ lấy các giá trị này từ session thay vì tin vào payload của Client.
            session.getAttributes().put(
                    "roomCode",
                    ticket.roomCode()
            );
            session.getAttributes().put(
                    "userId",
                    ticket.userId()
            );
            session.getAttributes().put(
                    "operator",
                    ticket.operator()
            );

            // Bước 4: Báo Registry biết người dùng vừa kết nối để cập nhật presence.
            // Registry có thể phát snapshot cho các session đã đăng ký trong phòng ngay tại đây.
            rooms.connected(
                    ticket.roomCode(),
                    ticket.userId(),
                    ticket.operator()
            );

            // Bước 5: Đăng ký session vào danh sách nhận broadcast của đúng phòng.
            // computeIfAbsent: nếu phòng chưa có tập session thì tạo một concurrent set;
            // nếu đã có thì tái sử dụng tập đó. add(session) thêm kết nối hiện tại.
            sessionsByRoom.computeIfAbsent(
                    ticket.roomCode(),
                    ignored -> ConcurrentHashMap.newKeySet()
            ).add(session);

            // Bước 6: Gửi snapshot hiện tại riêng cho Client mới kết nối.
            // Cần bước này vì session mới được thêm sau khi rooms.connected() phát snapshot.
            // Client có thể dùng snapshot để khởi tạo điểm số và trạng thái phòng trên UI.
            send(
                    session,
                    "snapshot",
                    rooms.get(ticket.roomCode())
            );
        } catch (Exception error) {
            // Nếu ticket hoặc quá trình đăng ký không hợp lệ, gửi thông báo lỗi cho Client.
            sendError(
                    session,
                    error
            );

            // Sau đó yêu cầu đóng kết nối vì không đáp ứng chính sách của ứng dụng.
            // Lưu ý: nếu sendError ném IOException thì lệnh close bên dưới không được thực hiện.
            session.close(CloseStatus.POLICY_VIOLATION);
        }
    }

    /**
     * Spring gọi khi Client gửi một WebSocket text message đến Server.
     * Sau khi kết nối đã thiết lập, mỗi lượt chấm chỉ gửi message trên socket đang mở,
     * không cần gửi HTTP Request hoặc thực hiện HTTP Upgrade lại.
     * Ví dụ payload: {"type":"judgeScore","side":"red","points":1}.
     *
     * @param session phiên kết nối của Client gửi message
     * @param message nội dung text nhận được qua WebSocket
     * @throws IOException nếu thao tác gửi phản hồi lỗi hoặc đóng kết nối gặp lỗi I/O
     */
    @Override
    protected void handleTextMessage(
            @NonNull WebSocketSession session,
            @NonNull TextMessage message) throws IOException {
        // Kiểm tra lại feature flag ở mỗi message, vì tính năng có thể bị tắt giữa buổi tập.
        if (!featureAccess.isEnabled("sparring")) {
            session.close(CloseStatus.POLICY_VIOLATION);
            return;
        }

        // Lấy danh tính và phòng đã được lưu từ bước thiết lập kết nối.
        String roomCode = (String) session.getAttributes().get("roomCode");
        UUID userId = (UUID) session.getAttributes().get("userId");

        // Không xử lý message nếu session chưa có đủ thông tin định danh.
        if (roomCode == null || userId == null) return;
        try {
            // Chuyển chuỗi JSON thành cây dữ liệu để đọc từng trường của lệnh.
            JsonNode payload = objectMapper.readTree(message.getPayload());

            // Chuyển lệnh đến Registry để xử lý nghiệp vụ:
            // roomCode, userId, operator lấy từ session; type, side, points lấy từ JSON.
            // Registry chịu trách nhiệm kiểm tra quyền, điều kiện chấm, đồng thuận và điểm số.
            // Sau khi xử lý, Registry phát snapshot; listener tại subscribe() sẽ broadcast.
            // Handler này không gửi ACK riêng cho từng lệnh thành công.
            rooms.command(
                    roomCode,
                    userId,
                    Boolean.TRUE.equals(session.getAttributes().get("operator")),
                    payload.path("type").asText(),
                    text(
                            payload,
                            "side"
                    ),
                    integer(
                            payload,
                            "points"
                    ),
                    longValue(
                            payload,
                            "positionMs"
                    )
            );
        } catch (Exception error) {
            // Phản hồi lỗi riêng cho Client gửi lệnh; không broadcast lỗi cho cả phòng.
            // Không chủ động đóng kết nối trong nhánh này nếu gửi lỗi thành công.
            sendError(
                    session,
                    error
            );
        }
    }

    /**
     * Spring gọi khi một phiên WebSocket đã đóng.
     * Dọn session khỏi danh sách broadcast và cập nhật trạng thái người dùng trong Registry.
     * Cần phân biệt một socket bị đóng với việc người dùng thực sự không còn socket nào.
     *
     * @param session phiên kết nối vừa đóng
     * @param status  mã và lý do đóng kết nối WebSocket (hiện chưa được sử dụng)
     */
    @Override
    public void afterConnectionClosed(
            @NonNull WebSocketSession session,
            @NonNull CloseStatus status) {
        // Đọc lại thông tin đã gắn vào session để tìm đúng phòng và người dùng.
        Object room = session.getAttributes().get("roomCode");
        Object user = session.getAttributes().get("userId");

        // Pattern matching: chỉ tiếp tục nếu room là String và user là UUID.
        if (room instanceof String roomCode && user instanceof UUID userId) {
            Set<WebSocketSession> sessions = sessionsByRoom.get(roomCode);
            if (sessions != null) {
                // Loại bỏ socket đã đóng để không tiếp tục gửi dữ liệu đến kết nối này.
                sessions.remove(session);

                // Một user có thể refresh trang hoặc mở nhiều tab: kiểm tra xem còn socket
                // nào đang mở của cùng user trong phòng hay không (không phân biệt vai trò).
                boolean hasAnotherSession =
                        sessions.stream().anyMatch(candidate -> userId.equals(candidate.getAttributes().get("userId")) && candidate.isOpen());

                // Chỉ thông báo mất kết nối cho Registry nếu không còn session nào như trên.
                // Registry quyết định có cần cập nhật presence hoặc tạm dừng buổi tập không.
                if (!hasAnotherSession)
                    rooms.disconnected(
                            roomCode,
                            userId,
                            Boolean.TRUE.equals(session.getAttributes().get("operator"))
                    );

                // Nếu phòng không còn session, xóa mục quản lý socket để giải phóng RAM.
                // remove(key, value) chỉ xóa nếu Map vẫn ánh xạ tới tập session đó.
                // Việc kiểm tra isEmpty rồi remove vẫn là hai thao tác riêng biệt.
                // Đây không phải thao tác xóa phòng đấu khỏi Registry.
                if (sessions.isEmpty()) sessionsByRoom.remove(
                        roomCode,
                        sessions
                );
            } else
                rooms.disconnected(
                        roomCode,
                        userId,
                        Boolean.TRUE.equals(session.getAttributes().get("operator"))
                ); // Không tìm thấy tập session: vẫn thông báo Registry.
        }
    }

    /**
     * Gửi cùng một loại message và dữ liệu đến các session đang mở trong một phòng.
     * Broadcast ở đây là lặp qua các kết nối WebSocket và gửi riêng từng kết nối,
     * không phải UDP broadcast hoặc gửi qua message broker.
     * Client gửi lệnh ban đầu cũng có thể nằm trong tập session nhận snapshot.
     *
     * @param roomCode mã phòng cần đồng bộ
     * @param type     loại message, ví dụ snapshot
     * @param data     dữ liệu cần gửi cho các Client
     * @throws IOException nếu một lần gửi hoặc đóng socket thất bại
     */
    private void broadcast(
            String roomCode,
            String type,
            Object data) throws IOException {
        // Đọc feature flag một lần cho lượt broadcast này.
        boolean enabled = featureAccess.isEnabled("sparring");

        // Chỉ duyệt session của đúng phòng; nếu không có phòng thì dùng tập rỗng.
        // Các lần gửi được thực hiện tuần tự trong thread đang gọi broadcast.
        for (WebSocketSession session : sessionsByRoom.getOrDefault(
                roomCode,
                Set.of()
        ))
            if (session.isOpen()) {
                // Nếu socket vẫn mở và tính năng đang bật thì gửi dữ liệu.
                if (enabled) send(
                        session,
                        type,
                        data
                );
                    // Nếu tính năng bị tắt thì đóng socket theo chính sách của ứng dụng.
                else session.close(CloseStatus.POLICY_VIOLATION);
            }
    }

    /**
     * Đóng gói dữ liệu theo cấu trúc JSON chung {"type": ..., "data": ...},
     * sau đó gửi một TextMessage qua kết nối WebSocket đã thiết lập.
     * Ví dụ: {"type":"snapshot","data":{...}}.
     * Đây là thao tác gửi từ Server xuống một Client cụ thể, không phải HTTP Response mới.
     * sendMessage thành công không đồng nghĩa Client đã xử lý hoặc hiển thị dữ liệu.
     */
    private void send(
            WebSocketSession session,
            String type,
            Object data) throws IOException {
        // Map.of tạo envelope, Jackson serialize thành JSON, TextMessage bọc chuỗi gửi đi.
        // Không có khóa hoặc hàng đợi gửi riêng theo session trong phương thức hiện tại.
        session.sendMessage(new TextMessage(objectMapper.writeValueAsString(Map.of(
                "type",
                type,
                "data",
                data
        ))));
    }

    /**
     * Gửi message loại error riêng cho Client gặp lỗi.
     * Với ApiException, sử dụng nội dung lỗi nghiệp vụ do ứng dụng cung cấp.
     * Với lỗi khác, dùng thông báo chung thay vì trả chi tiết exception nội bộ.
     */
    private void sendError(
            WebSocketSession session,
            Exception error) throws IOException {
        send(
                session,
                "error",
                Map.of(
                        "message",
                        error instanceof ApiException api ? api.responseDetail() : "Unable to process practice command"
                )
        );
    }

    /**
     * Trích xuất socket ticket từ query parameter trong URI kết nối WebSocket.
     * Ví dụ: wss://server/ws/practice?ticket=abc123 -> abc123.
     * Hàm chỉ lấy giá trị và kiểm tra có bị thiếu hay không; việc xác thực ticket
     * thuộc trách nhiệm của SparringSocketTicketService.resolve().
     */
    private static String ticketFrom(URI uri) {
        String value = UriComponentsBuilder.fromUri(uri).build().getQueryParams().getFirst("ticket");
        if (value == null || value.isBlank()) throw new IllegalArgumentException("Missing socket ticket");
        return value;
    }

    /**
     * Lấy một trường JSON dưới dạng String; trả null nếu trường thiếu hoặc là JSON null.
     * asText() có thể chuyển đổi giá trị khác kiểu; hàm không kiểm tra schema của payload.
     */
    private static String text(
            JsonNode node,
            String field) {
        return node.hasNonNull(field) ? node.get(field).asText() : null;
    }

    /**
     * Lấy một trường JSON dưới dạng Integer; trả null nếu trường thiếu hoặc là JSON null.
     * asInt() có thể ép kiểu hoặc trả 0 nếu không chuyển đổi được; việc kiểm tra
     * điểm số hợp lệ vẫn thuộc về Registry, không phải phương thức này.
     */
    private static Integer integer(
            JsonNode node,
            String field) {
        return node.hasNonNull(field) ? node.get(field).asInt() : null;
    }

    /**
     * Lấy một trường JSON dưới dạng Long; trả null nếu trường thiếu, là JSON null hoặc không phải số.
     * Dùng cho vị trí video (ms) của lệnh pause/seek; việc kiểm tra giới hạn thuộc về Registry.
     */
    private static Long longValue(
            JsonNode node,
            String field) {
        return node.hasNonNull(field) && node.get(field).isNumber() ? node.get(field).asLong() : null;
    }
}
