package com.dat.ai_receptionist_web.service.Sparring;

import com.dat.ai_receptionist_web.dto.Sparring.SparringPracticeCreateRequest;
import com.dat.ai_receptionist_web.dto.Sparring.SparringPracticeRoomResponse;
import com.dat.ai_receptionist_web.error.ApiException;
import com.dat.ai_receptionist_web.error.code.SparringErrorCode;
import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Value;
import jakarta.annotation.PostConstruct;

import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;

/**
 * Owner của state buổi tập trọng tài. Room này độc lập với SparringRoomRegistry để
 * điểm luyện tập, video, presence và quy tắc đồng thuận không làm đổi Đối kháng thật.
 */
@Service
public class SparringPracticeRoomRegistry {
    // Khi quá 15 giây kể từ lastSeen, trọng tài được xem là mất kết nối.
    private static final long HEARTBEAT_TIMEOUT_MS = 15_000;
    // Thời gian đếm ngược trước khi video bắt đầu hoặc tiếp tục chạy (3 giây).
    private static final long COUNTDOWN_MS = 3_000;
    // Thời hạn của từng phiếu chấm, lấy từ cấu hình backend.
    private final long scoringWindowMs;
    private final java.util.function.LongSupplier clock;
    private final ScheduledExecutorService ticker = Executors.newSingleThreadScheduledExecutor();
    // Vị trí video tối đa chấp nhận khi operator tua/dừng (6 giờ), chặn giá trị rác từ client.
    private static final long MAX_MEDIA_POSITION_MS = 6L * 60 * 60 * 1000;
    // Danh sách phòng trong RAM: roomCode -> Room. ConcurrentHashMap bảo vệ thao tác trên Map, không tự bảo vệ state
    // bên trong Room.
    private final ConcurrentHashMap<String, Room> rooms = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, UUID> roomTenants = new ConcurrentHashMap<>();
    // Tập callback nhận snapshot mới; cho phép đăng ký/hủy đăng ký đồng thời.
    private final Set<Consumer<SparringPracticeRoomResponse>> listeners = ConcurrentHashMap.newKeySet();

    /**
     * Khởi tạo bộ kiểm tra định kỳ ngay khi Spring tạo service.
     */
    public SparringPracticeRoomRegistry() {
        this(500, System::currentTimeMillis);
    }

    @org.springframework.beans.factory.annotation.Autowired
    public SparringPracticeRoomRegistry(
            @Value("${sparring.practice.scoring-window-ms:${SPARRING_PRACTICE_SCORING_WINDOW_MS:500}}") long scoringWindowMs,
            @Value("${app.background.sparring-practice-tick-ms:200}") long tickMs) {
        this(scoringWindowMs, System::currentTimeMillis, tickMs);
    }

    public SparringPracticeRoomRegistry(long scoringWindowMs) {
        this(scoringWindowMs, System::currentTimeMillis);
    }

    @PostConstruct
    void validateConfiguration() {
        if (scoringWindowMs <= 0) throw new IllegalArgumentException("SPARRING_PRACTICE_SCORING_WINDOW_MS must be positive");
    }

    SparringPracticeRoomRegistry(long scoringWindowMs, java.util.function.LongSupplier clock) {
        this(scoringWindowMs, clock, 200);
    }

    private SparringPracticeRoomRegistry(long scoringWindowMs, java.util.function.LongSupplier clock, long tickMs) {
        if (scoringWindowMs <= 0) throw new IllegalArgumentException("SPARRING_PRACTICE_SCORING_WINDOW_MS must be positive");
        this.scoringWindowMs = scoringWindowMs;
        this.clock = clock;
        ticker.scheduleAtFixedRate(this::tickAll, tickMs, tickMs, TimeUnit.MILLISECONDS);
    }

    @jakarta.annotation.PreDestroy
    void shutdown() {
        ticker.shutdownNow();
    }

    /**
     * Tạo phòng tập mới, cấp mã 4 chữ số và trả trạng thái ban đầu.
     */
    public SparringPracticeRoomResponse create(SparringPracticeCreateRequest request) {
        return create(request, null);
    }

    public SparringPracticeRoomResponse create(SparringPracticeCreateRequest request, UUID tenantId) {
        // Số trọng tài cần đồng thuận không được lớn hơn số trọng tài tối đa.
        if (request.consensusJudges() > request.maximumJudges()) throw invalid();
        // Thử tối đa 100 lần để tìm mã phòng chưa được sử dụng.
        for (int attempt = 0; attempt < 100; attempt++) {
            // Sinh mã từ 0000 đến 9999, giữ cả các số 0 ở đầu.
            String code = String.format(
                    "%04d",
                    ThreadLocalRandom.current().nextInt(10_000)
            );
            Room room = new Room(
                    code,
                    request.maximumJudges(),
                    request.consensusJudges()
            );
            // Kiểm tra và thêm nguyên tử: tránh hai thread tạo trùng mã phòng.
            if (rooms.putIfAbsent(
                    code,
                    room
            ) == null) {
                if (tenantId != null) {
                    roomTenants.put(code, tenantId);
                }
                return response(room.snapshot());
            }
        }
        throw new IllegalStateException("Unable to allocate practice room code");
    }

    public SparringPracticeRoomResponse get(String roomCode, UUID tenantId) {
        requireTenant(roomCode, tenantId);
        return get(roomCode);
    }

    public void requireTenant(String roomCode, UUID tenantId) {
        room(roomCode);
        UUID ownerTenantId = roomTenants.get(roomCode);
        if (tenantId == null || !tenantId.equals(ownerTenantId)) {
            throw new ApiException(SparringErrorCode.ROOM_NOT_FOUND);
        }
    }

    public String close(String roomCode, UUID tenantId) {
        requireTenant(roomCode, tenantId);
        roomTenants.remove(roomCode);
        return close(roomCode);
    }

    /**
     * Kiểm tra mã phòng có đang tồn tại trong bộ nhớ hay không.
     */
    public boolean exists(String roomCode) {
        return rooms.containsKey(roomCode);
    }

    /**
     * Lấy trạng thái hiện tại của phòng, không phát sự kiện cập nhật.
     */
    public SparringPracticeRoomResponse get(String roomCode) {
        return response(room(roomCode).snapshot());
    }

    /**
     * Đăng ký callback nhận snapshot của các phòng; close() trên kết quả sẽ hủy đăng ký.
     */
    public AutoCloseable onSnapshot(Consumer<SparringPracticeRoomResponse> listener) {
        listeners.add(listener);
        return () -> listeners.remove(listener);
    }

    /**
     * Ghi nhận người dùng kết nối vào phòng rồi thông báo trạng thái mới cho listeners.
     */
    public SparringPracticeRoomResponse connected(
            String roomCode,
            UUID userId,
            boolean operator) {
        Room room = room(roomCode);
        // Room tự khóa khi cập nhật trạng thái trọng tài và tạo snapshot.
        Snapshot snapshot = room.connected(
                userId,
                operator
        );
        // Phát snapshot sau khi phương thức synchronized của Room đã trả về.
        publish(snapshot);
        return response(snapshot);
    }

    /**
     * Xử lý ngắt kết nối trọng tài; operator không được quản lý presence tại đây.
     */
    public void disconnected(
            String roomCode,
            UUID userId,
            boolean operator) {
        // Bỏ qua operator hoặc phòng không còn tồn tại.
        if (operator || !exists(roomCode)) return;
        Snapshot snapshot = room(roomCode).disconnected(userId);
        publish(snapshot);
    }

    /**
     * Tiếp nhận lệnh không mang vị trí video (chấm điểm, ready, start...).
     */
    public SparringPracticeRoomResponse command(
            String roomCode,
            UUID userId,
            boolean operator,
            String type,
            String side,
            Integer points) {
        return command(
                roomCode,
                userId,
                operator,
                type,
                side,
                points,
                null
        );
    }

    /**
     * Tiếp nhận lệnh nghiệp vụ, xử lý trong Room rồi phát snapshot và trả DTO.
     * positionMs chỉ dùng cho pause/seek: vị trí video (ms) mà operator đang xem.
     */
    public SparringPracticeRoomResponse command(
            String roomCode,
            UUID userId,
            boolean operator,
            String type,
            String side,
            Integer points,
            Long positionMs) {
        // Lệnh được xử lý ngay trên thread gọi, không phải chờ scheduler 200 ms.
        Snapshot snapshot = room(roomCode).command(
                userId,
                operator,
                type,
                side,
                points,
                positionMs
        );
        // Mọi lệnh thành công đi qua đây đều phát snapshot, kể cả heartbeat hoặc lượt chấm chưa đủ đồng thuận.
        publish(snapshot); // Phát tán (publish(snapshot)) ngay lập tức tới toàn bộ Client trong phòng:
        return response(snapshot);
    }

    /**
     * Ghi nhận video đã upload và phát trạng thái mới cho listeners.
     */
    public SparringPracticeRoomResponse videoUploaded(
            String roomCode,
            String objectPath,
            String signedUrl) {
        Snapshot snapshot = room(roomCode).videoUploaded(
                objectPath,
                signedUrl
        );
        publish(snapshot);
        return response(snapshot);
    }

    /**
     * Đóng buổi tập và trả path để controller xóa object private khỏi storage.
     */
    public String close(String roomCode) {
        // Chỉ đánh dấu CLOSED và trả đường dẫn; không xóa Room hoặc publish tại đây.
        return room(roomCode).close();
    }

    /**
     * Xác định đường dẫn object video theo mã phòng hợp lệ.
     */
    public String expectedVideoPath(String roomCode) {
        return "practice/" + room(roomCode).code + "/video.mp4";
    }

    /**
     * Scheduler gọi hàm này để dọn buổi bị bỏ quên quá 24 giờ và giải phóng memory.
     */
    public List<String> removeAbandonedVideoPaths(long olderThanEpochMs) {
        // Thu thập đường dẫn video của các phòng bị loại khỏi registry để bên gọi dọn storage.
        List<String> paths = new ArrayList<>();
        rooms.forEach((code, room) -> {
            // Chỉ xóa nếu quá hạn và mapping vẫn trỏ đến đúng Room đang xét.
            if (room.lastTouched() < olderThanEpochMs && rooms.remove(
                    code,
                    room
            )) {
                String path = room.objectPath();
                if (path != null) paths.add(path);
            }
        });
        return paths;
    }

    /**
     * Tra cứu phòng và phân biệt mã sai định dạng với phòng không tồn tại.
     */
    private Room room(String code) {
        // Mã phòng phải có đúng 4 chữ số.
        if (code == null || !code.matches("\\d{4}")) throw new ApiException(SparringErrorCode.INVALID_ROOM_CODE);
        Room room = rooms.get(code);
        if (room == null) throw new ApiException(SparringErrorCode.ROOM_NOT_FOUND);
        return room;
    }

    /**
     * Duyệt các phòng để xử lý heartbeat timeout, countdown và hết cửa sổ chấm điểm.
     */
    private void tickAll() {
        for (Room room : rooms.values()) {
            Snapshot changed = room.tick();
            // Chỉ phát snapshot khi tick phát hiện thay đổi trạng thái.
            if (changed != null) publish(changed);
        }
    }

    /**
     * Chuyển snapshot sang DTO và gọi trực tiếp các listener đã đăng ký.
     */
    private void publish(Snapshot snapshot) {
        SparringPracticeRoomResponse value = response(snapshot);
        // Callback chạy đồng bộ trên thread gọi publish; không tự gửi WebSocket ở class này.
        listeners.forEach(listener -> listener.accept(value));
    }

    /**
     * Đóng gói snapshot nghiệp vụ thành response trả về cho tầng gọi.
     */
    private SparringPracticeRoomResponse response(Snapshot snapshot) {
        return new SparringPracticeRoomResponse(
                snapshot.code,
                snapshot.toDto()
        );
    }

    /**
     * Tạo lỗi chuẩn cho lệnh hoặc dữ liệu không hợp lệ.
     */
    private static ApiException invalid() {
        return new ApiException(SparringErrorCode.COMMAND_INVALID);
    }

    /**
     * Trạng thái của một phòng. Các phương thức synchronized khóa theo từng instance Room, không khóa toàn registry.
     */
    private final class Room {
        private record Vote(UUID userId, String key, long at) {}
        private final List<Vote> pendingVotes = new ArrayList<>();
        // Mã phòng, số trọng tài tối đa và ngưỡng đồng thuận được cố định khi tạo.
        private final String code;
        private final int maximumJudges;
        private final int consensusJudges;
        // userId -> trạng thái trọng tài; LinkedHashMap giữ thứ tự đăng ký. Truy cập nghiệp vụ dưới khóa Room.
        private final LinkedHashMap<UUID, JudgeState> judges = new LinkedHashMap<>();
        // State gốc được thay đổi trực tiếp trong RAM, không truy vấn database.
        private final Snapshot state;
        // Mốc hoạt động gần nhất dùng cho việc dọn phòng bị bỏ quên.
        private long lastTouched = clock.getAsLong();

        /**
         * Khởi tạo cấu hình và state WAITING của một phòng.
         */
        private Room(
                String code,
                int maximumJudges,
                int consensusJudges) {
            this.code = code;
            this.maximumJudges = maximumJudges;
            this.consensusJudges = consensusJudges;
            state = new Snapshot(
                    code,
                    maximumJudges,
                    consensusJudges
            );
        }

        /**
         * Sao chép trạng thái dưới khóa Room; lưu ý danh sách judges trong bản sao vẫn dùng tham chiếu chung.
         */
        synchronized Snapshot snapshot() {
            return state.copy(judges);
        }

        /**
         * Đăng ký trọng tài mới hoặc cập nhật trọng tài kết nối lại.
         */
        synchronized Snapshot connected(
                UUID userId,
                boolean operator) {
            lastTouched = clock.getAsLong();
            // Operator không chiếm vị trí trong danh sách trọng tài.
            if (!operator) {
                JudgeState judge = judges.get(userId);
                // Chỉ cấp vị trí mới cho userId chưa từng đăng ký trong phòng.
                if (judge == null) {
                    // Không cho thêm trọng tài khi đã đủ số vị trí, kể cả có người offline.
                    if (judges.size() >= maximumJudges) throw invalid();
                    judge = new JudgeState(judges.size() + 1);
                    judges.put(
                            userId,
                            judge
                    );
                }
                // Mỗi lần kết nối hoặc kết nối lại đều phải xác nhận ready lại.
                judge.connected = true;
                judge.ready = false;
                judge.lastSeen = clock.getAsLong();
            }
            return state.copy(judges);
        }

        /**
         * Đánh dấu trọng tài offline, bỏ ready và tạm dừng nếu phòng đang chạy hoặc đếm ngược.
         */
        synchronized Snapshot disconnected(UUID userId) {
            lastTouched = clock.getAsLong();
            JudgeState judge = judges.get(userId);
            if (judge == null) return state.copy(judges);
            judge.connected = false;
            judge.ready = false;
            pausePlayback();
            return state.copy(judges);
        }

        /**
         * Phân loại và xử lý lệnh trong cùng khóa Room để các thread không sửa state đồng thời.
         */
        synchronized Snapshot command(
                UUID userId,
                boolean operator,
                String type,
                String side,
                Integer points,
                Long positionMs) {
            // Ghi nhận hoạt động ngay khi nhận lệnh, trước khi kiểm tra hợp lệ.
            lastTouched = clock.getAsLong();
            // Heartbeat cập nhật thời điểm nhìn thấy trọng tài lần cuối.
            if ("heartbeat".equals(type)) {
                touch(
                        userId,
                        operator
                );
                return state.copy(judges);
            }
            // Trọng tài chỉ được ready sau khi có video; operator không gửi lệnh này.
            if ("ready".equals(type)) {
                if (operator || !state.videoUploaded) throw invalid();
                JudgeState judge = requireJudge(userId);
                judge.ready = true;
                judge.lastSeen = clock.getAsLong();
                return state.copy(judges);
            }
            // Cho phép trọng tài đang kết nối hủy trạng thái sẵn sàng.
            if ("notReady".equals(type)) {
                if (operator) throw invalid();
                requireJudge(userId).ready = false;
                return state.copy(judges);
            }
            // Lệnh chấm điểm được chuyển vào vote() khi vẫn đang giữ khóa Room.
            if ("judgeScore".equals(type)) return vote(
                    userId,
                    operator,
                    side,
                    points
            );
            // Các lệnh điều khiển phía dưới chỉ dành cho operator.
            if (!operator) throw new ApiException(SparringErrorCode.COMMAND_NOT_ALLOWED);
            // Start/resume chỉ yêu cầu đủ ngưỡng đồng thuận online, ready và có video.
            if ("start".equals(type) || "resume".equals(type)) {
                if (!canStart()) throw invalid();
                // Chuyển sang COUNTDOWN; scheduler sẽ chuyển RUNNING khi hết 3 giây.
                state.timelineVersion++;
                state.status = "COUNTDOWN";
                state.countdownEndsAt = clock.getAsLong() + COUNTDOWN_MS;
                return state.copy(judges);
            }
            // Operator dừng video: chốt vị trí rồi chuyển PAUSED để mọi client cùng dừng tại một điểm.
            if ("pause".equals(type)) {
                if (!"RUNNING".equals(state.status) && !"COUNTDOWN".equals(state.status)) throw invalid();
                pausePlayback();
                // Ưu tiên vị trí operator đang xem để khung hình dừng khớp với màn hình của họ.
                if (positionMs != null) state.mediaOffset = validPosition(positionMs);
                state.timelineVersion++;
                pendingVotes.clear();
                return state.copy(judges);
            }
            // Operator tua video: đặt lại vị trí gốc; nếu đang chạy thì tiếp tục chạy từ vị trí mới.
            if ("seek".equals(type)) {
                boolean running = "RUNNING".equals(state.status);
                if (!running && !"PAUSED".equals(state.status) && !"WAITING".equals(state.status)) throw invalid();
                state.mediaOffset = validPosition(positionMs);
                state.timelineVersion++;
                pendingVotes.clear();
                if (running) state.startedAt = clock.getAsLong();
                return state.copy(judges);
            }
            // Reset điểm, đồng hồ và lượt chấm; yêu cầu các trọng tài ready lại.
            if ("reset".equals(type)) {
                pendingVotes.clear();
                state.reset();
                judges.values().forEach(j -> j.ready = false);
                return state.copy(judges);
            }
            // Đánh dấu phòng đóng; không xóa phòng khỏi registry ở nhánh này.
            if ("close".equals(type)) {
                pendingVotes.clear();
            state.timelineVersion++;
            state.status = "CLOSED";
                return state.copy(judges);
            }
            // Khi video kết thúc, chốt offset nếu đang chạy rồi chuyển FINISHED.
            if ("videoEnded".equals(type)) {
                if ("RUNNING".equals(state.status))
                    state.mediaOffset += Math.max(
                            0,
                            clock.getAsLong() - state.startedAt
                    );
                state.startedAt = 0;
                pendingVotes.clear();
                state.timelineVersion++;
                state.status = "FINISHED";
                return state.copy(judges);
            }
            // Không nhận diện được loại lệnh.
            throw invalid();
        }

        /**
         * Ghi nhận metadata video; cho phép đổi video khi phòng ở trạng thái WAITING, PAUSED hoặc FINISHED.
         */
        synchronized Snapshot videoUploaded(
                String objectPath,
                String signedUrl) {
            lastTouched = clock.getAsLong();
            if ("RUNNING".equals(state.status)
                    || "COUNTDOWN".equals(state.status)
                    || "CLOSED".equals(state.status)) {
                throw invalid();
            }
            if (state.videoUploaded) {
                pendingVotes.clear();
                state.reset();
            }
            state.videoUploaded = true;
            state.objectPath = objectPath;
            state.videoUrl = signedUrl;
            return state.copy(judges);
        }

        /**
         * Đóng phòng và trả đường dẫn video để tầng gọi xử lý storage.
         */
        synchronized String close() {
            pendingVotes.clear();
            state.timelineVersion++;
            state.status = "CLOSED";
            return state.objectPath;
        }

        /**
         * Đọc thời điểm hoạt động cuối dưới khóa Room.
         */
        synchronized long lastTouched() {
            return lastTouched;
        }

        /**
         * Đọc đường dẫn object video dưới khóa Room.
         */
        synchronized String objectPath() {
            return state.objectPath;
        }

        /**
         * Kiểm tra các mốc thời gian của phòng; trả null nếu không có thay đổi cần phát.
         */
        synchronized Snapshot tick() {
            long now = clock.getAsLong();
            boolean changed = false;
            // Kiểm tra từng trọng tài: quá 15 giây kể từ lastSeen thì đánh dấu offline và pause nếu đang chạy/đếm
            // ngược.
            for (JudgeState judge : judges.values())
                if (judge.connected && now - judge.lastSeen > HEARTBEAT_TIMEOUT_MS) {
                    judge.connected = false;
                    judge.ready = false;
                    pausePlayback();
                    changed = true;
                }
            // Khi hết countdown, bắt đầu tính thời gian video chạy từ thời điểm tick hiện tại.
            if ("COUNTDOWN".equals(state.status) && now >= state.countdownEndsAt) {
                state.timelineVersion++;
                state.status = "RUNNING";
                state.startedAt = now;
                state.countdownEndsAt = 0;
                changed = true;
            }
            // Khi hết cửa sổ 2 giây, xóa lượt chấm và cho phép xét đồng thuận mới.
            pendingVotes.removeIf(v -> now - v.at() >= scoringWindowMs);
            return changed ? state.copy(judges) : null;
        }

        /**
         * Xét đồng thuận lượt chấm. Hàm private được gọi từ command() đang giữ khóa Room.
         */
        private Snapshot vote(
                UUID userId,
                boolean operator,
                String side,
                Integer points) {
            // Chỉ trọng tài được chấm khi RUNNING; bên red/blue và số điểm nguyên từ 1 đến 5.
            if (operator || !"RUNNING".equals(state.status) || !("red".equals(side) || "blue".equals(side)) || points == null || points < 1 || points > 5)
                throw invalid();
            // Xác minh userId là trọng tài đang kết nối trong phòng.
            requireJudge(userId);
            // Dùng thời điểm xử lý tại Server, không dùng timestamp lúc client bấm.
            long now = clock.getAsLong();
            pendingVotes.removeIf(v -> now - v.at() >= scoringWindowMs);
            String key = side + ":" + points;
            pendingVotes.add(new Vote(userId, key, now));
            Map<UUID, Vote> candidates = new LinkedHashMap<>();
            for (Vote vote : pendingVotes) {
                if (vote.key().equals(key)) candidates.putIfAbsent(vote.userId(), vote);
            }
            if (candidates.size() >= consensusJudges) {
                List<Vote> matched = candidates.values().stream().limit(consensusJudges).toList();
                pendingVotes.removeIf(v -> matched.stream().anyMatch(m -> m == v));
                if ("red".equals(side)) state.redScore += points;
                else state.blueScore += points;
            }
            // Trả snapshot kể cả khi chưa đủ phiếu; điểm chính thức có thể chưa đổi.
            return state.copy(judges);
        }

        /**
         * Cập nhật heartbeat của trọng tài đang kết nối; operator không có JudgeState ở đây.
         */
        private void touch(
                UUID userId,
                boolean operator) {
            if (!operator) {
                JudgeState j = requireJudge(userId);
                j.lastSeen = clock.getAsLong();
            }
        }

        /**
         * Tìm trọng tài theo userId và yêu cầu trạng thái đang kết nối.
         */
        private JudgeState requireJudge(UUID id) {
            JudgeState judge = judges.get(id);
            if (judge == null || !judge.connected) throw invalid();
            return judge;
        }

        /**
         * Kiểm tra vị trí video client gửi lên: bắt buộc có, không âm, không vượt giới hạn.
         */
        private static long validPosition(Long positionMs) {
            if (positionMs == null || positionMs < 0 || positionMs > MAX_MEDIA_POSITION_MS) throw invalid();
            return positionMs;
        }

        /**
         * Điều kiện start/resume: có video và đủ ngưỡng đồng thuận online + ready.
         */
        private boolean canStart() {
            return state.videoUploaded && judges.values().stream()
                    .filter(j -> j.connected && j.ready).count() >= consensusJudges;
        }

        /**
         * Tạm dừng phát (mất kết nối hoặc operator dừng); giữ lại vị trí video để có thể resume.
         */
        private void pausePlayback() {
            state.timelineVersion++;
            pendingVotes.clear();
            if ("RUNNING".equals(state.status)) {
                // Cộng thời gian đã chạy kể từ lần bắt đầu/resume gần nhất vào offset.
                state.mediaOffset += Math.max(
                        0,
                        clock.getAsLong() - state.startedAt
                );
                state.startedAt = 0;
                state.status = "PAUSED";
                // Nếu đang đếm ngược thì chuyển PAUSED trực tiếp.
            } else if ("COUNTDOWN".equals(state.status)) state.status = "PAUSED";
        }
    }

    /**
     * Trạng thái presence của một trọng tài trong phòng.
     */
    private static final class JudgeState {
        // Vị trí được cấp theo thứ tự tham gia.
        final int position;
        // Đang kết nối với phòng hay không.
        boolean connected;
        // Đã xác nhận sẵn sàng luyện tập hay chưa.
        boolean ready;
        // Epoch milliseconds của lần ghi nhận heartbeat/ready/kết nối gần nhất.
        long lastSeen;

        JudgeState(int position) {
            this.position = position;
        }
    }

    /**
     * State nghiệp vụ và bản sao dùng để tạo DTO; không phải bản sao sâu hoàn toàn.
     */
    private final class Snapshot {
        // Thông tin định danh và cấu hình phòng.
        final String code;
        final int maximumJudges;
        final int consensusJudges;
        // Điểm chính thức của hai bên, chỉ tăng khi đủ đồng thuận.
        int redScore;
        int blueScore;
        // Vòng đời phòng: WAITING, COUNTDOWN, RUNNING, PAUSED, FINISHED, CLOSED.
        String status = "WAITING";
        // Mốc thời gian kết thúc đếm ngược (epoch milliseconds); được xóa khi bắt đầu chạy hoặc reset.
        long countdownEndsAt;
        // Tổng thời gian video đã chạy được tích lũy qua các lần tạm dừng.
        long mediaOffset;
        long timelineVersion;
        // Mốc bắt đầu chạy gần nhất; được xóa khi pause trong RUNNING, videoEnded hoặc reset.
        long startedAt;
        // Cờ video đã sẵn sàng, đường dẫn object và URL có chữ ký.
        boolean videoUploaded;
        String objectPath;
        String videoUrl;

        /**
         * Khởi tạo snapshot với cấu hình cố định của phòng.
         */
        Snapshot(
                String code,
                int maximumJudges,
                int consensusJudges) {
            this.code = code;
            this.maximumJudges = maximumJudges;
            this.consensusJudges = consensusJudges;
        }

        /**
         * Sao chép các trường state và phiếu chấm sang snapshot mới.
         */
        Snapshot copy(Map<UUID, JudgeState> judges) {
            Snapshot copy = new Snapshot(
                    code,
                    maximumJudges,
                    consensusJudges
            );
            copy.redScore = redScore;
            copy.blueScore = blueScore;
            copy.status = status;
            copy.countdownEndsAt = countdownEndsAt;
            copy.mediaOffset = mediaOffset;
            copy.timelineVersion = timelineVersion;
            copy.startedAt = startedAt;
            copy.videoUploaded = videoUploaded;
            copy.objectPath = objectPath;
            copy.videoUrl = videoUrl;
            // Lưu ý: chỉ gán tham chiếu judges, không sao chép Map/JudgeState; chưa đảm bảo snapshot độc lập khi đọc
            // ngoài khóa.
            copy.judges = judges;
            return copy;
        }

        // Danh sách trọng tài dùng khi chuyển snapshot thành DTO; mặc định rỗng.
        private Map<UUID, JudgeState> judges = Map.of();

        /**
         * Tạo DTO hiển thị cho bên gọi hoặc listener từ trạng thái hiện tại.
         */
        SparringPracticeRoomResponse.Snapshot toDto() {
            // Nếu RUNNING, cộng thời gian đã chạy từ startedAt đến hiện tại vào offset.
            long offset = mediaOffset + ("RUNNING".equals(status) ? Math.max(
                    0,
                    clock.getAsLong() - startedAt
            ) : 0);
            // Chuyển JudgeState thành DTO gồm vị trí, connected và ready.
            List<SparringPracticeRoomResponse.Judge> list =
                    judges.values().stream().map(j -> new SparringPracticeRoomResponse.Judge(
                            j.position,
                            j.connected,
                            j.ready
                    )).toList();
            // Tính lại điều kiện sẵn sàng của toàn phòng.
            boolean ready =
                    videoUploaded && judges.values().stream()
                            .filter(j -> j.connected && j.ready).count() >= consensusJudges;
            // Trả thời hạn cấu hình theo giây, gồm cả phần thập phân.
            return new SparringPracticeRoomResponse.Snapshot(
                    code,
                    maximumJudges,
                    consensusJudges,
                    scoringWindowMs / 1000.0,
                    redScore,
                    blueScore,
                    status,
                    countdownEndsAt,
                    offset,
                    videoUrl,
                    videoUploaded,
                    ready,
                    list,
                    timelineVersion
            );
        }

        /**
         * Reset điểm, trạng thái chạy và phiếu chấm; giữ cấu hình phòng và metadata video.
         */
        void reset() {
            timelineVersion++;
            redScore = 0;
            blueScore = 0;
            status = "WAITING";
            countdownEndsAt = 0;
            mediaOffset = 0;
            startedAt = 0;
        }
    }
}
