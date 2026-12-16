package com.dat.ai_receptionist_web.domain.Game;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.UUID;

@Getter
@Setter
@Entity
@Table(name = "game_content_catalog", schema = "game")
public class GameContentCatalog {
    public static final String TYPE_MISSION_TEMPLATE = "MISSION_TEMPLATE";
    public static final String TYPE_QUIZ_QUESTION = "QUIZ_QUESTION";

    @Id
    @Column(name = "content_id")
    private UUID id;

    @Column(name = "tenant_id")
    private UUID tenantId;

    @Column(name = "content_type", nullable = false, length = 24)
    private String contentType;

    @Column(name = "code", length = 64)
    private String code;

    @Column(name = "content_version", nullable = false)
    private int contentVersion = 1;

    @Column(name = "group_name", nullable = false, length = 32)
    private String groupName;

    @Column(name = "category", length = 64)
    private String category;

    @Column(name = "difficulty", length = 16)
    private String difficulty;

    @Column(name = "tier", length = 16)
    private String tier;

    @Column(name = "status", nullable = false, length = 24)
    private String status = "APPROVED";

    @Column(name = "title", length = 160)
    private String title;

    @Column(name = "body", nullable = false, columnDefinition = "TEXT")
    private String body = "";

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "spec", nullable = false, columnDefinition = "jsonb")
    private String specJson = "{}";

    @Column(name = "approved_by_user_id")
    private UUID approvedByUserId;

    @Column(name = "approved_at")
    private Instant approvedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();
}
