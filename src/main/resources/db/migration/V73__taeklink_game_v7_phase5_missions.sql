-- V73: TaekLink Game V7 Phase 5 — Missions, Entitlements, Quiz Bank, 6-Axis Stats & Active Form
-- Strictly additive: zero drops or destructive mutations to V71/V72 tables.
-- All tenant-scoped tables enforce PostgreSQL RLS (tenant_id = security.current_tenant_id()).

-- ---------------------------------------------------------------------------
-- 1. Mission Template Catalog & Tenant Bindings
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS game.game_v7_mission_template (
    template_pk_id UUID PRIMARY KEY,
    tenant_id UUID NULL REFERENCES core.tenant(tenant_id),
    template_id VARCHAR(32) NOT NULL,
    template_version INTEGER NOT NULL DEFAULT 1,
    mission_group VARCHAR(24) NOT NULL CHECK (
        mission_group IN ('FITNESS', 'TECHNIQUE', 'TKD_KNOWLEDGE', 'CENTER_KNOWLEDGE', 'ATTENDANCE', 'GAME')
    ),
    verification_kind VARCHAR(24) NOT NULL CHECK (
        verification_kind IN ('AI_CAMERA', 'QUIZ', 'COACH_CONFIRM', 'BACKEND_GAME')
    ),
    motion_id VARCHAR(32) NULL,
    challenge_mode VARCHAR(32) NULL,
    quiz_category VARCHAR(64) NULL,
    tier VARCHAR(16) NOT NULL CHECK (tier IN ('STANDARD', 'ADVANCED', 'META')),
    title VARCHAR(120) NOT NULL DEFAULT '',
    description TEXT NOT NULL DEFAULT '',
    supported_difficulties_json TEXT NOT NULL DEFAULT '["EASY","MEDIUM","HARD"]',
    difficulty_profiles_json TEXT NOT NULL DEFAULT '{}',
    stat_weights_json TEXT NOT NULL DEFAULT '{}',
    reward_policy_json TEXT NOT NULL DEFAULT '{}',
    safety_eligibility_json TEXT NOT NULL DEFAULT '{}',
    experimental_economy_flag BOOLEAN NOT NULL DEFAULT TRUE,
    released BOOLEAN NOT NULL DEFAULT FALSE,
    created_at TIMESTAMP NOT NULL DEFAULT now(),
    updated_at TIMESTAMP NOT NULL DEFAULT now()
);

CREATE UNIQUE INDEX IF NOT EXISTS uk_game_v7_template_global
    ON game.game_v7_mission_template (template_id, template_version)
    WHERE tenant_id IS NULL;

CREATE UNIQUE INDEX IF NOT EXISTS uk_game_v7_template_tenant
    ON game.game_v7_mission_template (tenant_id, template_id, template_version)
    WHERE tenant_id IS NOT NULL;

CREATE INDEX IF NOT EXISTS idx_game_v7_template_released_group
    ON game.game_v7_mission_template (released, mission_group, tier);

-- ---------------------------------------------------------------------------
-- 2. Additive columns on game_mission_assignment + game_v7_daily_slot
-- ---------------------------------------------------------------------------
ALTER TABLE game.game_mission_assignment
    ADD COLUMN IF NOT EXISTS business_date DATE NULL,
    ADD COLUMN IF NOT EXISTS swap_used BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN IF NOT EXISTS standard_completed_count INTEGER NOT NULL DEFAULT 0,
    ADD COLUMN IF NOT EXISTS milestones_claimed_json TEXT NOT NULL DEFAULT '[]',
    ADD COLUMN IF NOT EXISTS daily_duration_used_sec INTEGER NOT NULL DEFAULT 0;

CREATE TABLE IF NOT EXISTS game.game_v7_daily_slot (
    daily_slot_id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL REFERENCES core.tenant(tenant_id),
    student_id UUID NOT NULL,
    daily_assignment_id UUID NOT NULL REFERENCES game.game_mission_assignment(assignment_id),
    business_date DATE NOT NULL,
    slot_id VARCHAR(32) NOT NULL,
    slot_type VARCHAR(24) NOT NULL CHECK (
        slot_type IN ('STD_PHYSICAL', 'STD_KNOWLEDGE', 'ADV_PHYSICAL', 'ATTENDANCE')
    ),
    template_id VARCHAR(32) NOT NULL,
    template_version INTEGER NOT NULL DEFAULT 1,
    mission_group VARCHAR(24) NOT NULL,
    playable_difficulty VARCHAR(16) NOT NULL CHECK (playable_difficulty IN ('EASY', 'MEDIUM', 'HARD')),
    unlocked_difficulty_max VARCHAR(16) NOT NULL CHECK (unlocked_difficulty_max IN ('EASY', 'MEDIUM', 'HARD')),
    state VARCHAR(24) NOT NULL DEFAULT 'ASSIGNED' CHECK (
        state IN ('ASSIGNED', 'READY', 'ATTEMPTING', 'SUBMITTED', 'VERIFIED', 'REJECTED', 'UNSCORABLE', 'REWARDED')
    ),
    first_completed_at TIMESTAMP NULL,
    eligible BOOLEAN NOT NULL DEFAULT TRUE,
    ineligible_reason VARCHAR(128) NULL,
    fallback_template_id VARCHAR(32) NULL,
    created_at TIMESTAMP NOT NULL DEFAULT now(),
    updated_at TIMESTAMP NOT NULL DEFAULT now(),
    CONSTRAINT uk_game_v7_daily_slot_student_date_slot UNIQUE (tenant_id, student_id, business_date, slot_id),
    CONSTRAINT uk_game_v7_daily_slot_assignment_slot UNIQUE (daily_assignment_id, slot_id)
);

CREATE INDEX IF NOT EXISTS idx_game_v7_daily_slot_assignment
    ON game.game_v7_daily_slot (daily_assignment_id);

-- ---------------------------------------------------------------------------
-- 3. Additive columns on game_mission_attempt (Lease, Motion, Elapsed Accounting)
-- ---------------------------------------------------------------------------
ALTER TABLE game.game_mission_attempt
    ADD COLUMN IF NOT EXISTS slot_id VARCHAR(32) NULL,
    ADD COLUMN IF NOT EXISTS entitlement_index INTEGER NULL,
    ADD COLUMN IF NOT EXISTS template_id VARCHAR(32) NULL,
    ADD COLUMN IF NOT EXISTS template_version INTEGER NULL,
    ADD COLUMN IF NOT EXISTS difficulty VARCHAR(16) NULL,
    ADD COLUMN IF NOT EXISTS challenge_mode VARCHAR(32) NULL,
    ADD COLUMN IF NOT EXISTS motion_id VARCHAR(32) NULL,
    ADD COLUMN IF NOT EXISTS algorithm_version VARCHAR(32) NULL,
    ADD COLUMN IF NOT EXISTS status VARCHAR(24) NOT NULL DEFAULT 'CREATED',
    ADD COLUMN IF NOT EXISTS quality_factor DOUBLE PRECISION NULL,
    ADD COLUMN IF NOT EXISTS lease_token VARCHAR(128) NULL,
    ADD COLUMN IF NOT EXISTS device_id VARCHAR(128) NULL,
    ADD COLUMN IF NOT EXISTS lease_expires_at TIMESTAMP NULL,
    ADD COLUMN IF NOT EXISTS revision INTEGER NOT NULL DEFAULT 1,
    ADD COLUMN IF NOT EXISTS started_at TIMESTAMP NOT NULL DEFAULT now(),
    ADD COLUMN IF NOT EXISTS submitted_at TIMESTAMP NULL,
    ADD COLUMN IF NOT EXISTS accounted_elapsed_ms BIGINT NOT NULL DEFAULT 0,
    ADD COLUMN IF NOT EXISTS retry_count INTEGER NOT NULL DEFAULT 0,
    ADD COLUMN IF NOT EXISTS valid_count INTEGER NOT NULL DEFAULT 0,
    ADD COLUMN IF NOT EXISTS miss_count INTEGER NOT NULL DEFAULT 0,
    ADD COLUMN IF NOT EXISTS max_combo INTEGER NOT NULL DEFAULT 0,
    ADD COLUMN IF NOT EXISTS events_summary_json TEXT NULL,
    ADD COLUMN IF NOT EXISTS verification_reason VARCHAR(128) NULL,
    ADD COLUMN IF NOT EXISTS reward_claim_id UUID NULL,
    ADD COLUMN IF NOT EXISTS idempotency_key VARCHAR(128) NULL;

CREATE INDEX IF NOT EXISTS idx_game_mission_attempt_active_lease
    ON game.game_mission_attempt (tenant_id, student_id, slot_id, status);

CREATE UNIQUE INDEX IF NOT EXISTS uk_game_mission_attempt_idempotency
    ON game.game_mission_attempt (tenant_id, student_id, idempotency_key)
    WHERE idempotency_key IS NOT NULL;

-- ---------------------------------------------------------------------------
-- 4. Mission Entitlements (3+2 Sequential Quiz Unlock & Reservation)
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS game.game_v7_mission_entitlement (
    entitlement_id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL REFERENCES core.tenant(tenant_id),
    student_id UUID NOT NULL,
    daily_assignment_id UUID NOT NULL REFERENCES game.game_mission_assignment(assignment_id),
    slot_id VARCHAR(32) NOT NULL,
    entitlement_index INTEGER NOT NULL CHECK (entitlement_index BETWEEN 0 AND 4),
    source VARCHAR(16) NOT NULL CHECK (source IN ('FREE', 'QUIZ')),
    status VARCHAR(16) NOT NULL CHECK (status IN ('LOCKED', 'AVAILABLE', 'RESERVED', 'CONSUMED')),
    reserved_attempt_id UUID NULL,
    consumed_attempt_id UUID NULL,
    unlock_proof_id UUID NULL,
    created_at TIMESTAMP NOT NULL DEFAULT now(),
    updated_at TIMESTAMP NOT NULL DEFAULT now(),
    CONSTRAINT uk_game_v7_entitlement_slot_idx UNIQUE (daily_assignment_id, slot_id, entitlement_index),
    CONSTRAINT uk_game_v7_entitlement_unlock_proof UNIQUE (unlock_proof_id)
);

CREATE INDEX IF NOT EXISTS idx_game_v7_entitlement_student_assignment
    ON game.game_v7_mission_entitlement (tenant_id, student_id, daily_assignment_id);

-- ---------------------------------------------------------------------------
-- 5. Additive columns on game_quiz_attempt
-- ---------------------------------------------------------------------------
ALTER TABLE game.game_quiz_attempt
    ALTER COLUMN assignment_id DROP NOT NULL;

ALTER TABLE game.game_quiz_attempt
    ADD COLUMN IF NOT EXISTS purpose VARCHAR(16) NULL,
    ADD COLUMN IF NOT EXISTS target_slot_id VARCHAR(32) NULL,
    ADD COLUMN IF NOT EXISTS target_entitlement_index INTEGER NULL,
    ADD COLUMN IF NOT EXISTS unlock_proof_id UUID NULL,
    ADD COLUMN IF NOT EXISTS mode VARCHAR(16) NULL,
    ADD COLUMN IF NOT EXISTS group_name VARCHAR(32) NULL,
    ADD COLUMN IF NOT EXISTS question_version INTEGER NOT NULL DEFAULT 1,
    ADD COLUMN IF NOT EXISTS status VARCHAR(24) NOT NULL DEFAULT 'IN_PROGRESS',
    ADD COLUMN IF NOT EXISTS score INTEGER NOT NULL DEFAULT 0,
    ADD COLUMN IF NOT EXISTS total_questions INTEGER NOT NULL DEFAULT 0,
    ADD COLUMN IF NOT EXISTS answers_json TEXT NULL,
    ADD COLUMN IF NOT EXISTS feedback_json TEXT NULL,
    ADD COLUMN IF NOT EXISTS idempotency_key VARCHAR(128) NULL,
    ADD COLUMN IF NOT EXISTS started_at TIMESTAMP NOT NULL DEFAULT now(),
    ADD COLUMN IF NOT EXISTS expires_at TIMESTAMP NULL,
    ADD COLUMN IF NOT EXISTS revision INTEGER NOT NULL DEFAULT 1;

CREATE UNIQUE INDEX IF NOT EXISTS uk_game_quiz_attempt_unlock_proof
    ON game.game_quiz_attempt (unlock_proof_id)
    WHERE unlock_proof_id IS NOT NULL;

CREATE UNIQUE INDEX IF NOT EXISTS uk_game_quiz_attempt_idempotency
    ON game.game_quiz_attempt (tenant_id, student_id, idempotency_key)
    WHERE idempotency_key IS NOT NULL;

-- ---------------------------------------------------------------------------
-- 6. Quiz Question Bank & Student Wrong-Answer Review Queue
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS game.game_v7_quiz_question (
    question_id UUID PRIMARY KEY,
    tenant_id UUID NULL REFERENCES core.tenant(tenant_id),
    group_name VARCHAR(32) NOT NULL CHECK (group_name IN ('TKD_KNOWLEDGE', 'CENTER_KNOWLEDGE')),
    question_type VARCHAR(16) NOT NULL CHECK (question_type IN ('ABCD', 'TRUE_FALSE', 'MATCHING')),
    difficulty VARCHAR(16) NOT NULL CHECK (difficulty IN ('EASY', 'MEDIUM', 'HARD')),
    category VARCHAR(64) NOT NULL DEFAULT 'GENERAL',
    question_version INTEGER NOT NULL DEFAULT 1,
    prompt TEXT NOT NULL,
    options_json TEXT NOT NULL DEFAULT '[]',
    matching_pairs_json TEXT NULL,
    correct_answer_json TEXT NOT NULL,
    explanation TEXT NOT NULL DEFAULT '',
    media_url VARCHAR(512) NULL,
    approval_status VARCHAR(24) NOT NULL DEFAULT 'PENDING_REVIEW' CHECK (
        approval_status IN ('PENDING_REVIEW', 'APPROVED', 'REJECTED')
    ),
    approved_by_user_id UUID NULL,
    approved_at TIMESTAMP NULL,
    created_at TIMESTAMP NOT NULL DEFAULT now(),
    updated_at TIMESTAMP NOT NULL DEFAULT now(),
    CONSTRAINT chk_game_v7_quiz_center_tenant CHECK (group_name <> 'CENTER_KNOWLEDGE' OR tenant_id IS NOT NULL)
);

CREATE INDEX IF NOT EXISTS idx_game_v7_quiz_question_pool
    ON game.game_v7_quiz_question (group_name, approval_status, difficulty, tenant_id);

CREATE TABLE IF NOT EXISTS game.game_v7_quiz_review_queue (
    review_id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL REFERENCES core.tenant(tenant_id),
    student_id UUID NOT NULL,
    question_id UUID NOT NULL REFERENCES game.game_v7_quiz_question(question_id),
    quiz_attempt_id UUID NULL REFERENCES game.game_quiz_attempt(quiz_attempt_id),
    wrong_count INTEGER NOT NULL DEFAULT 1 CHECK (wrong_count >= 1),
    mastered BOOLEAN NOT NULL DEFAULT FALSE,
    last_wrong_at TIMESTAMP NOT NULL DEFAULT now(),
    next_review_at TIMESTAMP NULL,
    created_at TIMESTAMP NOT NULL DEFAULT now(),
    CONSTRAINT uk_game_v7_quiz_review_student_question UNIQUE (tenant_id, student_id, question_id)
);

-- ---------------------------------------------------------------------------
-- 7. Student 6-Axis Stat Growth & Active Form (Per-Group Dates + Unified Form)
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS game.game_v7_student_stat_form (
    stat_form_id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL REFERENCES core.tenant(tenant_id),
    student_id UUID NOT NULL,
    p_str DOUBLE PRECISION NOT NULL DEFAULT 0 CHECK (p_str >= 0 AND p_str <= 100),
    p_end DOUBLE PRECISION NOT NULL DEFAULT 0 CHECK (p_end >= 0 AND p_end <= 100),
    p_spd DOUBLE PRECISION NOT NULL DEFAULT 0 CHECK (p_spd >= 0 AND p_spd <= 100),
    p_ref DOUBLE PRECISION NOT NULL DEFAULT 0 CHECK (p_ref >= 0 AND p_ref <= 100),
    p_acc DOUBLE PRECISION NOT NULL DEFAULT 0 CHECK (p_acc >= 0 AND p_acc <= 100),
    p_int DOUBLE PRECISION NOT NULL DEFAULT 0 CHECK (p_int >= 0 AND p_int <= 100),
    f_str DOUBLE PRECISION NOT NULL DEFAULT 100 CHECK (f_str >= 50 AND f_str <= 100),
    f_end DOUBLE PRECISION NOT NULL DEFAULT 100 CHECK (f_end >= 50 AND f_end <= 100),
    f_spd DOUBLE PRECISION NOT NULL DEFAULT 100 CHECK (f_spd >= 50 AND f_spd <= 100),
    f_ref DOUBLE PRECISION NOT NULL DEFAULT 100 CHECK (f_ref >= 50 AND f_ref <= 100),
    f_acc DOUBLE PRECISION NOT NULL DEFAULT 100 CHECK (f_acc >= 50 AND f_acc <= 100),
    f_int DOUBLE PRECISION NOT NULL DEFAULT 100 CHECK (f_int >= 50 AND f_int <= 100),
    last_qualified_str DATE NULL,
    last_qualified_end DATE NULL,
    last_qualified_spd DATE NULL,
    last_qualified_ref DATE NULL,
    last_qualified_acc DATE NULL,
    last_qualified_int DATE NULL,
    last_decay_str DATE NULL,
    last_decay_end DATE NULL,
    last_decay_spd DATE NULL,
    last_decay_ref DATE NULL,
    last_decay_acc DATE NULL,
    last_decay_int DATE NULL,
    daily_stat_points_used DOUBLE PRECISION NOT NULL DEFAULT 0 CHECK (daily_stat_points_used >= 0),
    daily_stat_business_date DATE NULL,
    revision INTEGER NOT NULL DEFAULT 1,
    created_at TIMESTAMP NOT NULL DEFAULT now(),
    updated_at TIMESTAMP NOT NULL DEFAULT now(),
    CONSTRAINT uk_game_v7_student_stat_form UNIQUE (tenant_id, student_id)
);

-- ---------------------------------------------------------------------------
-- 8. Coach Approved Rest / Sick / Injury Freeze Overrides
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS game.game_v7_coach_rest_override (
    override_id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL REFERENCES core.tenant(tenant_id),
    student_id UUID NOT NULL,
    rest_date DATE NOT NULL,
    reason_type VARCHAR(24) NOT NULL DEFAULT 'REST' CHECK (reason_type IN ('REST', 'SICK', 'INJURY')),
    note VARCHAR(256) NULL,
    approved_by_user_id UUID NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT now(),
    CONSTRAINT uk_game_v7_coach_rest_override UNIQUE (tenant_id, student_id, rest_date)
);

-- ---------------------------------------------------------------------------
-- 9. Per-Student Sequential Difficulty Unlock State (EASY -> MEDIUM -> HARD)
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS game.game_v7_student_difficulty_unlock (
    unlock_id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL REFERENCES core.tenant(tenant_id),
    student_id UUID NOT NULL,
    template_id VARCHAR(32) NOT NULL,
    unlocked_difficulty_max VARCHAR(16) NOT NULL DEFAULT 'EASY' CHECK (
        unlocked_difficulty_max IN ('EASY', 'MEDIUM', 'HARD')
    ),
    updated_at TIMESTAMP NOT NULL DEFAULT now(),
    CONSTRAINT uk_game_v7_student_diff_unlock UNIQUE (tenant_id, student_id, template_id)
);

-- ---------------------------------------------------------------------------
-- 10. Enable & Force PostgreSQL Row-Level Security on All New Tables
-- ---------------------------------------------------------------------------
DO $$
DECLARE
    tbl TEXT;
BEGIN
    FOREACH tbl IN ARRAY ARRAY[
        'game_v7_daily_slot',
        'game_v7_mission_entitlement',
        'game_v7_quiz_review_queue',
        'game_v7_student_stat_form',
        'game_v7_coach_rest_override',
        'game_v7_student_difficulty_unlock'
    ]
    LOOP
        EXECUTE format('ALTER TABLE game.%I ENABLE ROW LEVEL SECURITY', tbl);
        EXECUTE format('ALTER TABLE game.%I FORCE ROW LEVEL SECURITY', tbl);
        EXECUTE format('DROP POLICY IF EXISTS tenant_isolation_policy ON game.%I', tbl);
        EXECUTE format(
            'CREATE POLICY tenant_isolation_policy ON game.%I USING (tenant_id = security.current_tenant_id()) WITH CHECK (tenant_id = security.current_tenant_id())',
            tbl
        );
    END LOOP;
END $$;

-- Catalog templates: readable if global (tenant_id IS NULL) or owned by current tenant; writable only for current tenant.
ALTER TABLE game.game_v7_mission_template ENABLE ROW LEVEL SECURITY;
ALTER TABLE game.game_v7_mission_template FORCE ROW LEVEL SECURITY;
DROP POLICY IF EXISTS tenant_isolation_policy ON game.game_v7_mission_template;
CREATE POLICY tenant_isolation_policy ON game.game_v7_mission_template
    USING (tenant_id IS NULL OR tenant_id = security.current_tenant_id())
    WITH CHECK (tenant_id = security.current_tenant_id());

-- Quiz questions: global TKD_KNOWLEDGE readable by all tenants; CENTER_KNOWLEDGE strictly tenant-isolated.
ALTER TABLE game.game_v7_quiz_question ENABLE ROW LEVEL SECURITY;
ALTER TABLE game.game_v7_quiz_question FORCE ROW LEVEL SECURITY;
DROP POLICY IF EXISTS tenant_isolation_policy ON game.game_v7_quiz_question;
CREATE POLICY tenant_isolation_policy ON game.game_v7_quiz_question
    USING ((tenant_id IS NULL AND group_name = 'TKD_KNOWLEDGE') OR tenant_id = security.current_tenant_id())
    WITH CHECK (tenant_id = security.current_tenant_id());

-- ---------------------------------------------------------------------------
-- 11. Seed Initial Released Mission Templates (Experimental Economy Flagged)
-- ---------------------------------------------------------------------------
INSERT INTO game.game_v7_mission_template (
    template_pk_id, tenant_id, template_id, template_version, mission_group, verification_kind,
    motion_id, challenge_mode, quiz_category, tier, title, description,
    supported_difficulties_json, difficulty_profiles_json, stat_weights_json,
    reward_policy_json, safety_eligibility_json, experimental_economy_flag, released
) VALUES
    (
        '10000000-0000-0000-0000-000000000101', NULL, 'FIT-01', 1, 'FITNESS', 'AI_CAMERA',
        'HIGH_KNEE_RUN', 'REP', NULL, 'STANDARD',
        'Chạy nâng cao đùi', 'Thực hiện động tác chạy nâng cao đùi đúng nhịp trước camera.',
        '["EASY","MEDIUM","HARD"]',
        '{"EASY":{"targetCount":12,"maxDurationSec":25,"baseStatPoints":2,"qualityBonusMax":1},"MEDIUM":{"targetCount":18,"maxDurationSec":25,"baseStatPoints":3,"qualityBonusMax":1},"HARD":{"targetCount":24,"maxDurationSec":30,"baseStatPoints":4,"qualityBonusMax":2}}',
        '{"END":0.5,"SPD":0.5}',
        '{"baseCoins":30,"baseExp":40,"experimental":true}',
        '{"minAge":6,"injuryExcludeTags":["KNEE","ANKLE"]}',
        TRUE, TRUE
    ),
    (
        '10000000-0000-0000-0000-000000000102', NULL, 'FIT-02', 1, 'FITNESS', 'AI_CAMERA',
        'HIGH_KNEE_RAISE', 'REP', NULL, 'STANDARD',
        'Nâng gối từng chân', 'Nâng gối cao ngang hông luân phiên hai chân.',
        '["EASY","MEDIUM","HARD"]',
        '{"EASY":{"targetCount":10,"maxDurationSec":25,"baseStatPoints":2,"qualityBonusMax":1},"MEDIUM":{"targetCount":14,"maxDurationSec":25,"baseStatPoints":3,"qualityBonusMax":1},"HARD":{"targetCount":20,"maxDurationSec":30,"baseStatPoints":4,"qualityBonusMax":2}}',
        '{"STR":0.4,"END":0.6}',
        '{"baseCoins":30,"baseExp":40,"experimental":true}',
        '{"minAge":6,"injuryExcludeTags":["KNEE"]}',
        TRUE, TRUE
    ),
    (
        '10000000-0000-0000-0000-000000000103', NULL, 'TEC-01', 1, 'TECHNIQUE', 'AI_CAMERA',
        'HIGH_LEG_SWING', 'PRECISION', NULL, 'STANDARD',
        'Đá lăng thẳng chân', 'Đá lăng thẳng chân lên mục tiêu giữ thăng bằng thân trên.',
        '["EASY","MEDIUM","HARD"]',
        '{"EASY":{"targetCount":8,"maxDurationSec":25,"targetZone":0.65,"baseStatPoints":2,"qualityBonusMax":1},"MEDIUM":{"targetCount":12,"maxDurationSec":25,"targetZone":0.75,"baseStatPoints":3,"qualityBonusMax":1},"HARD":{"targetCount":16,"maxDurationSec":30,"targetZone":0.85,"baseStatPoints":4,"qualityBonusMax":2}}',
        '{"ACC":0.6,"STR":0.4}',
        '{"baseCoins":35,"baseExp":45,"experimental":true}',
        '{"minAge":7,"injuryExcludeTags":["HIP","HAMSTRING"]}',
        TRUE, TRUE
    ),
    (
        '10000000-0000-0000-0000-000000000104', NULL, 'TEC-02', 1, 'TECHNIQUE', 'AI_CAMERA',
        'LEG_FLICK', 'RANDOM_REFLEX', NULL, 'STANDARD',
        'Đá tống phản xạ', 'Phản xạ đúng bên trái/phải khi tín hiệu xuất hiện.',
        '["EASY","MEDIUM","HARD"]',
        '{"EASY":{"targetCount":8,"maxDurationSec":25,"cueWindowMs":1600,"baseStatPoints":2,"qualityBonusMax":1},"MEDIUM":{"targetCount":12,"maxDurationSec":25,"cueWindowMs":1300,"baseStatPoints":3,"qualityBonusMax":1},"HARD":{"targetCount":16,"maxDurationSec":30,"cueWindowMs":1000,"baseStatPoints":4,"qualityBonusMax":2}}',
        '{"REF":0.6,"SPD":0.4}',
        '{"baseCoins":35,"baseExp":45,"experimental":true}',
        '{"minAge":7,"injuryExcludeTags":["KNEE","ANKLE"]}',
        TRUE, TRUE
    ),
    (
        '10000000-0000-0000-0000-000000000105', NULL, 'TEC-03', 1, 'TECHNIQUE', 'AI_CAMERA',
        'PUNCH_TARGET', 'COMBO', NULL, 'STANDARD',
        'Đấm thẳng mục tiêu', 'Đấm thẳng vào vùng mục tiêu ảo theo nhịp combo.',
        '["EASY","MEDIUM","HARD"]',
        '{"EASY":{"targetCount":10,"maxDurationSec":25,"baseStatPoints":2,"qualityBonusMax":1},"MEDIUM":{"targetCount":15,"maxDurationSec":25,"baseStatPoints":3,"qualityBonusMax":1},"HARD":{"targetCount":20,"maxDurationSec":30,"baseStatPoints":4,"qualityBonusMax":2}}',
        '{"STR":0.5,"ACC":0.5}',
        '{"baseCoins":30,"baseExp":40,"experimental":true}',
        '{"minAge":6,"injuryExcludeTags":["SHOULDER","WRIST"]}',
        TRUE, TRUE
    ),
    (
        '10000000-0000-0000-0000-000000000201', NULL, 'ADV-FIT-01', 1, 'FITNESS', 'AI_CAMERA',
        'HIGH_KNEE_RUN', 'SPEED_UP', NULL, 'ADVANCED',
        'Thử thách tăng tốc nâng gối', 'Giữ nhịp chạy nâng cao đùi khi tốc độ tăng dần.',
        '["EASY","MEDIUM","HARD"]',
        '{"EASY":{"targetCount":16,"maxDurationSec":30,"baseStatPoints":3,"qualityBonusMax":2},"MEDIUM":{"targetCount":22,"maxDurationSec":30,"baseStatPoints":4,"qualityBonusMax":2},"HARD":{"targetCount":28,"maxDurationSec":30,"baseStatPoints":5,"qualityBonusMax":2}}',
        '{"END":0.5,"SPD":0.5}',
        '{"baseCoins":50,"baseExp":70,"advancedMultiplier":1.5,"experimental":true}',
        '{"minAge":8,"requiresCoachApproval":false,"injuryExcludeTags":["KNEE","ANKLE"]}',
        TRUE, TRUE
    ),
    (
        '10000000-0000-0000-0000-000000000202', NULL, 'ADV-TEC-01', 1, 'TECHNIQUE', 'AI_CAMERA',
        'LEG_FLICK', 'SURVIVAL', NULL, 'ADVANCED',
        'Thử thách sinh tồn đá phản xạ', 'Hoàn thành chuỗi đá phản xạ với tối đa 3 lần lỡ nhịp.',
        '["EASY","MEDIUM","HARD"]',
        '{"EASY":{"targetCount":10,"maxDurationSec":30,"cueWindowMs":1400,"baseStatPoints":3,"qualityBonusMax":2},"MEDIUM":{"targetCount":14,"maxDurationSec":30,"cueWindowMs":1150,"baseStatPoints":4,"qualityBonusMax":2},"HARD":{"targetCount":18,"maxDurationSec":30,"cueWindowMs":950,"baseStatPoints":5,"qualityBonusMax":2}}',
        '{"REF":0.5,"ACC":0.5}',
        '{"baseCoins":55,"baseExp":75,"advancedMultiplier":1.75,"experimental":true}',
        '{"minAge":8,"requiresCoachApproval":false,"injuryExcludeTags":["KNEE","ANKLE"]}',
        TRUE, TRUE
    ),
    (
        '10000000-0000-0000-0000-000000000301', NULL, 'TKQ-01', 1, 'TKD_KNOWLEDGE', 'QUIZ',
        NULL, NULL, 'TERMINOLOGY_RULES', 'STANDARD',
        'Kiến thức Taekwondo', 'Trả lời câu hỏi thuật ngữ, luật thi đấu và lễ nghi võ đạo.',
        '["EASY","MEDIUM","HARD"]',
        '{"EASY":{"targetCount":3,"maxDurationSec":60,"baseStatPoints":2,"qualityBonusMax":0},"MEDIUM":{"targetCount":4,"maxDurationSec":60,"baseStatPoints":3,"qualityBonusMax":0},"HARD":{"targetCount":5,"maxDurationSec":60,"baseStatPoints":4,"qualityBonusMax":0}}',
        '{"INT":1.0}',
        '{"baseCoins":25,"baseExp":35,"experimental":true}',
        '{}',
        TRUE, TRUE
    ),
    (
        '10000000-0000-0000-0000-000000000302', NULL, 'CTQ-01', 1, 'CENTER_KNOWLEDGE', 'QUIZ',
        NULL, NULL, 'DOJO_VALUES', 'STANDARD',
        'Kiến thức Câu lạc bộ', 'Tìm hiểu nội quy, lịch tập và tinh thần võ đường của bạn.',
        '["EASY","MEDIUM","HARD"]',
        '{"EASY":{"targetCount":3,"maxDurationSec":60,"baseStatPoints":2,"qualityBonusMax":0},"MEDIUM":{"targetCount":4,"maxDurationSec":60,"baseStatPoints":3,"qualityBonusMax":0},"HARD":{"targetCount":5,"maxDurationSec":60,"baseStatPoints":4,"qualityBonusMax":0}}',
        '{"INT":1.0}',
        '{"baseCoins":25,"baseExp":35,"experimental":true}',
        '{}',
        TRUE, TRUE
    ),
    (
        '10000000-0000-0000-0000-000000000401', NULL, 'ATT-01', 1, 'ATTENDANCE', 'COACH_CONFIRM',
        NULL, NULL, NULL, 'STANDARD',
        'Điểm danh buổi tập', 'Huấn luyện viên xác nhận điểm danh buổi tập tại võ đường.',
        '["EASY"]',
        '{"EASY":{"targetCount":1,"maxDurationSec":0,"baseStatPoints":0,"qualityBonusMax":0}}',
        '{"END":0.5,"INT":0.5}',
        '{"baseCoins":20,"baseExp":30,"experimental":true}',
        '{}',
        TRUE, TRUE
    )
ON CONFLICT DO NOTHING;

-- ---------------------------------------------------------------------------
-- 12. Seed Sample APPROVED TKD_KNOWLEDGE Questions (ABCD, TRUE_FALSE, MATCHING)
-- ---------------------------------------------------------------------------
INSERT INTO game.game_v7_quiz_question (
    question_id, tenant_id, group_name, question_type, difficulty, category, question_version,
    prompt, options_json, matching_pairs_json, correct_answer_json, explanation,
    approval_status, approved_at
) VALUES
    (
        '20000000-0000-0000-0000-000000000001', NULL, 'TKD_KNOWLEDGE', 'ABCD', 'EASY', 'ETIQUETTE', 1,
        'Trong Taekwondo, khẩu lệnh "Charyeot" có nghĩa là gì?',
        '[{"id":"A","label":"Nghiêm"},{"id":"B","label":"Chào"},{"id":"C","label":"Bắt đầu"},{"id":"D","label":"Nghỉ"}]',
        NULL,
        '{"optionId":"A"}',
        '"Charyeot" (차렷) là khẩu lệnh đứng nghiêm trước khi chào ("Gyeongnye").',
        'APPROVED', now()
    ),
    (
        '20000000-0000-0000-0000-000000000002', NULL, 'TKD_KNOWLEDGE', 'ABCD', 'EASY', 'TERMINOLOGY', 1,
        'Đòn đá thẳng về phía trước trong Taekwondo gọi là gì?',
        '[{"id":"A","label":"Dollyo Chagi"},{"id":"B","label":"Ap Chagi"},{"id":"C","label":"Yop Chagi"},{"id":"D","label":"Naeryo Chagi"}]',
        NULL,
        '{"optionId":"B"}',
        '"Ap Chagi" (앞차기) là đòn đá thẳng về phía trước bằng ức bàn chân.',
        'APPROVED', now()
    ),
    (
        '20000000-0000-0000-0000-000000000003', NULL, 'TKD_KNOWLEDGE', 'TRUE_FALSE', 'EASY', 'SAFETY', 1,
        'Đúng hay sai: Cần khởi động kỹ khớp cổ chân, đầu gối và hông trước khi tập các đòn đá cao.',
        '[{"id":"TRUE","label":"Đúng"},{"id":"FALSE","label":"Sai"}]',
        NULL,
        '{"optionId":"TRUE"}',
        'Khởi động kỹ giúp tăng biên độ khớp và phòng tránh chấn thương cơ gân kheo, đầu gối.',
        'APPROVED', now()
    ),
    (
        '20000000-0000-0000-0000-000000000004', NULL, 'TKD_KNOWLEDGE', 'ABCD', 'MEDIUM', 'SPARRING_RULES', 1,
        'Trong thi đấu đối kháng (Kyorugi), đòn đá hợp lệ vào vùng đầu (không xoay) thường được tính bao nhiêu điểm?',
        '[{"id":"A","label":"1 điểm"},{"id":"B","label":"2 điểm"},{"id":"C","label":"3 điểm"},{"id":"D","label":"5 điểm"}]',
        NULL,
        '{"optionId":"C"}',
        'Theo luật WT Kyorugi, đòn đá hợp lệ vào đầu (không xoay) được 3 điểm; đá xoay vào đầu được 5 điểm.',
        'APPROVED', now()
    ),
    (
        '20000000-0000-0000-0000-000000000005', NULL, 'TKD_KNOWLEDGE', 'MATCHING', 'MEDIUM', 'TERMINOLOGY', 1,
        'Ghép các số đếm tiếng Hàn với giá trị tương ứng:',
        '[]',
        '[{"leftId":"L1","leftLabel":"Hana (하나)","rightId":"R1","rightLabel":"1"},{"leftId":"L2","leftLabel":"Dul (둘)","rightId":"R2","rightLabel":"2"},{"leftId":"L3","leftLabel":"Set (셋)","rightId":"R3","rightLabel":"3"}]',
        '{"pairs":[{"leftId":"L1","rightId":"R1"},{"leftId":"L2","rightId":"R2"},{"leftId":"L3","rightId":"R3"}]}',
        'Ba số đếm cơ bản trong phòng tập Taekwondo là Hana (1), Dul (2), Set (3).',
        'APPROVED', now()
    ),
    (
        '20000000-0000-0000-0000-000000000006', NULL, 'TKD_KNOWLEDGE', 'TRUE_FALSE', 'HARD', 'POOMSAE', 1,
        'Đúng hay sai: Trong bài quyền Taegeuk Il Jang (Thái cực số 1), thế tấn chủ đạo là Ap Kubi (tấn dài) và Ap Seogi (tấn đi).',
        '[{"id":"TRUE","label":"Đúng"},{"id":"FALSE","label":"Sai"}]',
        NULL,
        '{"optionId":"TRUE"}',
        'Taegeuk 1 Jang sử dụng chủ yếu Ap Seogi và Ap Kubi để rèn thăng bằng và bước chuyển căn bản.',
        'APPROVED', now()
    )
ON CONFLICT DO NOTHING;
