package com.dat.ai_receptionist_web.domain.Game;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.UUID;

/**
 * Phiên chơi game của học viên (lượt chạy, thử thách boss hoặc trận đấu).
 */
@Getter
@Setter
@Entity
@Table(name = "game_play_session", schema = "game")
public class GamePlaySession {
    /**
     * Loại phiên lượt chạy phiêu lưu.
     */
    public static final String TYPE_RUN = "RUN";

    /**
     * Loại phiên thử thách boss.
     */
    public static final String TYPE_BOSS_ATTEMPT = "BOSS_ATTEMPT";

    /**
     * Loại phiên trận đấu.
     */
    public static final String TYPE_BATTLE = "BATTLE";

    /**
     * Mã định danh duy nhất của phiên chơi.
     */
    @Id
    @Column(name = "session_id")
    private UUID id;

    /**
     * Mã định danh học viên sở hữu phiên chơi.
     */
    @Column(name = "student_id", nullable = false)
    private UUID studentId;

    /**
     * Loại phiên chơi ({@code RUN}, {@code BOSS_ATTEMPT}, {@code BATTLE}).
     */
    @Column(name = "session_type", nullable = false, length = 24)
    private String sessionType;

    /**
     * Mã phiên cha nếu đây là phiên con.
     */
    @Column(name = "parent_session_id")
    private UUID parentSessionId;

    /**
     * Chế độ chơi của phiên.
     */
    @Column(name = "mode", length = 32)
    private String mode;

    /**
     * Mã mục tiêu hoặc ải đang thực hiện.
     */
    @Column(name = "target_id", nullable = false, length = 64)
    private String targetId;

    /**
     * Mức độ khó của phiên chơi.
     */
    @Column(name = "difficulty", length = 16)
    private String difficulty;

    /**
     * Phiên bản danh mục dữ liệu áp dụng cho phiên.
     */
    @Column(name = "catalog_version", length = 32)
    private String catalogVersion;

    /**
     * Trạng thái hiện tại của phiên chơi.
     */
    @Column(name = "status", nullable = false, length = 32)
    private String status;

    /**
     * Kết quả sau khi kết thúc phiên chơi.
     */
    @Column(name = "outcome", length = 32)
    private String outcome;

    /**
     * Giá trị seed ngẫu nhiên phục vụ tái lập phiên chơi.
     */
    @Column(name = "seed")
    private Long seed;

    /**
     * Phiên bản trạng thái dùng cho đồng bộ phiên.
     */
    @Column(name = "state_version", nullable = false)
    private int stateVersion = 1;

    /**
     * Số thứ tự sự kiện hoặc hành động cuối cùng đã xử lý.
     */
    @Column(name = "last_seq", nullable = false)
    private int lastSeq = 0;

    /**
     * Mã phiên con đang hoạt động (nếu có).
     */
    @Column(name = "active_child_session_id")
    private UUID activeChildSessionId;

    /**
     * Trạng thái chi tiết của phiên chơi dạng JSON.
     */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "state_json", nullable = false, columnDefinition = "jsonb")
    private String stateJson = "{}";

    /**
     * Danh sách kỹ năng được đề xuất trong phiên dạng JSON.
     */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "skill_offers", nullable = false, columnDefinition = "jsonb")
    private String skillOffersJson = "[]";

    /**
     * Thời điểm bắt đầu phiên chơi.
     */
    @Column(name = "started_at", nullable = false)
    private Instant startedAt = Instant.now();

    /**
     * Thời điểm kết thúc phiên chơi.
     */
    @Column(name = "ended_at")
    private Instant endedAt;

    /**
     * Thời điểm cập nhật phiên chơi gần nhất.
     */
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();
}
