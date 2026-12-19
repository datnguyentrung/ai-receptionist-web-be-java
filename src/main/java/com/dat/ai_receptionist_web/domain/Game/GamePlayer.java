package com.dat.ai_receptionist_web.domain.Game;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.UUID;

/**
 * Hồ sơ người chơi game gắn với học viên.
 */
@Getter
@Setter
@Entity
@Table(name = "game_player", schema = "game")
public class GamePlayer {
    /**
     * Mã định danh duy nhất của người chơi.
     */
    @Id
    @Column(name = "player_id")
    private UUID id;

    /**
     * Mã định danh học viên tương ứng.
     */
    @Column(name = "student_id", nullable = false)
    private UUID studentId;

    /**
     * Mã ngoại hình nhân vật hiển thị của người chơi.
     */
    @Column(name = "visual_id", nullable = false, length = 16)
    private String visualId = "P01";

    /**
     * Điểm kinh nghiệm tích lũy của tài khoản.
     */
    @Column(name = "account_xp", nullable = false)
    private int accountXp = 0;

    /**
     * Cấp độ hiện tại của tài khoản.
     */
    @Column(name = "account_level", nullable = false)
    private int accountLevel = 1;

    /**
     * Ải cao nhất người chơi đã vượt qua.
     */
    @Column(name = "highest_stage_cleared", nullable = false)
    private int highestStageCleared = 0;

    /**
     * Mã bộ thẻ đang được kích hoạt.
     */
    @Column(name = "active_deck_id")
    private UUID activeDeckId;

    /**
     * Danh hiệu đang hiển thị của người chơi.
     */
    @Column(name = "active_title", length = 80)
    private String activeTitle;

    /**
     * Mã khung avatar đang sử dụng.
     */
    @Column(name = "active_frame_id", length = 32)
    private String activeFrameId;

    /**
     * Cờ cho biết người chơi có tham gia bảng xếp hạng hay không.
     */
    @Column(name = "leaderboard_opt_in", nullable = false)
    private boolean leaderboardOptIn = false;

    /**
     * Cờ đánh dấu đã hoàn thành hướng dẫn tân thủ.
     */
    @Column(name = "tutorial_completed", nullable = false)
    private boolean tutorialCompleted = false;

    /**
     * Phiên bản danh mục thẻ và kỹ năng đang áp dụng.
     */
    @Column(name = "active_catalog_version", nullable = false, length = 32)
    private String activeCatalogVersion = "6.0.0";

    /**
     * Phiên bản danh mục phiêu lưu đang áp dụng.
     */
    @Column(name = "adventure_catalog_version", nullable = false, length = 32)
    private String adventureCatalogVersion = "v7.1";

    /**
     * Danh sách ID các chương đã mở khóa dạng JSON.
     */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "unlocked_chapter_ids", nullable = false, columnDefinition = "jsonb")
    private String unlockedChapterIds = "[\"ch1_dojo\"]";

    /**
     * Danh sách ID các chương đã hoàn thành dạng JSON.
     */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "completed_chapter_ids", nullable = false, columnDefinition = "jsonb")
    private String completedChapterIds = "[]";

    /**
     * Danh sách ID tuyệt kỹ đã sở hữu dạng JSON.
     */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "owned_ultimate_ids", nullable = false, columnDefinition = "jsonb")
    private String ownedUltimateIds = "[\"cuon360\"]";

    /**
     * Mã tuyệt kỹ đang trang bị.
     */
    @Column(name = "equipped_ultimate_id", nullable = false, length = 64)
    private String equippedUltimateId = "cuon360";

    /**
     * Danh sách ID trang phục đã sở hữu dạng JSON.
     */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "owned_skin_ids", nullable = false, columnDefinition = "jsonb")
    private String ownedSkinIds = "[\"tbot_classic\"]";

    /**
     * Mã trang phục đang sử dụng.
     */
    @Column(name = "active_skin_id", nullable = false, length = 64)
    private String activeSkinId = "tbot_classic";

    /**
     * Danh sách ID kỹ thuật đã sở hữu dạng JSON.
     */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "owned_technique_ids", nullable = false, columnDefinition = "jsonb")
    private String ownedTechniqueIds = "[\"tolo\",\"bande\"]";

    /**
     * Danh sách kỹ thuật đang trang bị trong bộ kỹ năng dạng JSON.
     */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "equipped_loadout", nullable = false, columnDefinition = "jsonb")
    private String equippedLoadout = "[\"tolo\",\"bande\"]";

    /**
     * Số lượng ô trang bị kỹ năng đã mở khóa.
     */
    @Column(name = "unlocked_loadout_slots", nullable = false)
    private int unlockedLoadoutSlots = 2;

    /**
     * Các cờ trạng thái hướng dẫn đã xem dạng JSON.
     */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "tutorial_flags", nullable = false, columnDefinition = "jsonb")
    private String tutorialFlags = "{}";

    /**
     * Tiến độ và trạng thái thành tựu của người chơi dạng JSON.
     */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "achievements", nullable = false, columnDefinition = "jsonb")
    private String achievements = "{}";

    /**
     * Trạng thái mở khóa các mức độ khó dạng JSON.
     */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "difficulty_unlocks", nullable = false, columnDefinition = "jsonb")
    private String difficultyUnlocks = "{}";

    /**
     * Danh sách các bộ thẻ của người chơi dạng JSON.
     */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "decks", nullable = false, columnDefinition = "jsonb")
    private String decks = "[]";

    /**
     * Đội hình chiến đấu hiện tại dạng JSON.
     */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "formation", nullable = false, columnDefinition = "jsonb")
    private String formation = "[]";

    /**
     * Lịch sử và số sao vượt ải dạng JSON.
     */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "stage_clears", nullable = false, columnDefinition = "jsonb")
    private String stageClears = "{}";

    /**
     * Phiên bản bản ghi phục vụ khóa lạc quan.
     */
    @Version
    @Column(name = "version", nullable = false)
    private int version = 0;

    /**
     * Thời điểm tạo hồ sơ người chơi.
     */
    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    /**
     * Thời điểm cập nhật hồ sơ gần nhất.
     */
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();
}
