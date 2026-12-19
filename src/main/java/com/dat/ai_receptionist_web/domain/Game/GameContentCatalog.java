package com.dat.ai_receptionist_web.domain.Game;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.UUID;

/**
 * Danh mục nội dung game (mẫu nhiệm vụ và câu hỏi quiz).
 */
@Getter
@Setter
@Entity
@Table(name = "game_content_catalog", schema = "game")
public class GameContentCatalog {
    /**
     * Loại nội dung mẫu nhiệm vụ.
     */
    public static final String TYPE_MISSION_TEMPLATE = "MISSION_TEMPLATE";
    /**
     * Loại nội dung câu hỏi trắc nghiệm (quiz).
     */
    public static final String TYPE_QUIZ_QUESTION = "QUIZ_QUESTION";

    /**
     * Mã định danh duy nhất của mục nội dung.
     */
    @Id
    @Column(name = "content_id")
    private UUID id;

    /**
     * Loại nội dung (MISSION_TEMPLATE hoặc QUIZ_QUESTION).
     */
    @Column(name = "content_type", nullable = false, length = 24)
    private String contentType;

    /**
     * Mã code định danh nội dung.
     */
    @Column(name = "code", length = 64)
    private String code;

    /**
     * Phiên bản của nội dung.
     */
    @Column(name = "content_version", nullable = false)
    private int contentVersion = 1;

    /**
     * Tên nhóm phân loại nội dung.
     */
    @Column(name = "group_name", nullable = false, length = 32)
    private String groupName;

    /**
     * Danh mục chủ đề của nội dung.
     */
    @Column(name = "category", length = 64)
    private String category;

    /**
     * Mức độ khó của nội dung.
     */
    @Column(name = "difficulty", length = 16)
    private String difficulty;

    /**
     * Cấp bậc (tier) áp dụng cho nội dung.
     */
    @Column(name = "tier", length = 16)
    private String tier;

    /**
     * Trạng thái duyệt của nội dung (ví dụ: APPROVED).
     */
    @Column(name = "status", nullable = false, length = 24)
    private String status = "APPROVED";

    /**
     * Tiêu đề hiển thị của nội dung.
     */
    @Column(name = "title", length = 160)
    private String title;

    /**
     * Nội dung mô tả hoặc đề bài chi tiết.
     */
    @Column(name = "body", nullable = false, columnDefinition = "TEXT")
    private String body = "";

    /**
     * Đặc tả cấu hình chi tiết dưới dạng JSON.
     */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "spec", nullable = false, columnDefinition = "jsonb")
    private String specJson = "{}";

    /**
     * Mã người dùng đã phê duyệt nội dung.
     */
    @Column(name = "approved_by_user_id")
    private UUID approvedByUserId;

    /**
     * Thời điểm nội dung được phê duyệt.
     */
    @Column(name = "approved_at")
    private Instant approvedAt;

    /**
     * Thời điểm tạo bản ghi nội dung.
     */
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    /**
     * Thời điểm cập nhật bản ghi nội dung gần nhất.
     */
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();
}
