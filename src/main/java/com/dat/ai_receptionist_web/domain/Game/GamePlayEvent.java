package com.dat.ai_receptionist_web.domain.Game;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.UUID;

/**
 * Sự kiện phát sinh trong một phiên chơi game của học viên.
 */
@Getter
@Setter
@Entity
@Table(name = "game_play_event", schema = "game")
public class GamePlayEvent {
    /**
     * Loại sự kiện diễn biến trong lượt chơi.
     */
    public static final String KIND_RUN_EVENT = "RUN_EVENT";
    /**
     * Loại sự kiện biên nhận lệnh từ client.
     */
    public static final String KIND_COMMAND_RECEIPT = "COMMAND_RECEIPT";

    /**
     * Mã định danh duy nhất của sự kiện.
     */
    @Id
    @Column(name = "event_id")
    private UUID id;

    /**
     * Mã phiên chơi game phát sinh sự kiện.
     */
    @Column(name = "session_id", nullable = false)
    private UUID sessionId;

    /**
     * Mã học viên liên quan đến sự kiện.
     */
    @Column(name = "student_id")
    private UUID studentId;

    /**
     * Phân loại sự kiện (RUN_EVENT hoặc COMMAND_RECEIPT).
     */
    @Column(name = "event_kind", nullable = false, length = 24)
    private String eventKind;

    /**
     * Số thứ tự tuần tự của sự kiện trong phiên.
     */
    @Column(name = "seq")
    private Integer seq;

    /**
     * Mã hành động gắn với sự kiện (nếu có).
     */
    @Column(name = "action_id")
    private UUID actionId;

    /**
     * Tên loại sự kiện cụ thể.
     */
    @Column(name = "event_type", nullable = false, length = 64)
    private String eventType;

    /**
     * Phiên bản trạng thái được chấp nhận khi xử lý sự kiện.
     */
    @Column(name = "accepted_version")
    private Integer acceptedVersion;

    /**
     * Dữ liệu chi tiết của sự kiện dưới dạng JSON.
     */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "payload", nullable = false, columnDefinition = "jsonb")
    private String payloadJson = "{}";

    /**
     * Thời điểm ghi nhận sự kiện.
     */
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();
}
