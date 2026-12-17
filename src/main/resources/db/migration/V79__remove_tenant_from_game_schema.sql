-- ============================================================================
-- V79: Remove tenant scoping from all game.* tables (shared global game data)
-- ============================================================================
-- 1. Disable & drop tenant_isolation_policy RLS on all 15 game.* tables.
-- 2. Deduplicate any multi-tenant rows per global unique key before dropping tenant_id.
-- 3. Drop old (tenant_id, ...) constraints/indexes and recreate global ones.
-- 4. Drop tenant_id column from all 15 game.* tables.
-- 5. Reset empty/unstarted game_mission_day rows so 8 slots re-initialize cleanly.
-- ============================================================================

DO $$
DECLARE
    tbl TEXT;
BEGIN
    FOREACH tbl IN ARRAY ARRAY[
        'game_player',
        'game_player_stats',
        'game_wallet',
        'game_reward_ledger',
        'game_play_session',
        'game_play_event',
        'game_content_catalog',
        'game_mission_day',
        'game_activity_record',
        'game_assessment_evidence',
        'game_attendance_entitlement',
        'game_gameplay_lease',
        'game_parent_policy',
        'game_quiz_review_queue'
    ]
    LOOP
        IF to_regclass('game.' || tbl) IS NOT NULL THEN
            EXECUTE format('DROP POLICY IF EXISTS tenant_isolation_policy ON game.%I', tbl);
            EXECUTE format('ALTER TABLE game.%I NO FORCE ROW LEVEL SECURITY', tbl);
            EXECUTE format('ALTER TABLE game.%I DISABLE ROW LEVEL SECURITY', tbl);
        END IF;
    END LOOP;
END $$;

-- ----------------------------------------------------------------------------
-- Deduplicate multi-tenant rows before creating global unique constraints
-- ----------------------------------------------------------------------------
DO $$
BEGIN
    -- game_player: keep highest level/xp or latest updated_at per student_id
    IF to_regclass('game.game_player') IS NOT NULL THEN
        DELETE FROM game.game_player p
        USING (
            SELECT player_id,
                   ROW_NUMBER() OVER (
                       PARTITION BY student_id
                       ORDER BY account_level DESC, account_xp DESC, updated_at DESC, player_id ASC
                   ) AS rn
            FROM game.game_player
        ) d
        WHERE p.player_id = d.player_id AND d.rn > 1;
    END IF;

    -- game_player_stats: keep latest updated_at per student_id
    IF to_regclass('game.game_player_stats') IS NOT NULL THEN
        DELETE FROM game.game_player_stats s
        USING (
            SELECT stat_id,
                   ROW_NUMBER() OVER (
                       PARTITION BY student_id
                       ORDER BY updated_at DESC, stat_id ASC
                   ) AS rn
            FROM game.game_player_stats
        ) d
        WHERE s.stat_id = d.stat_id AND d.rn > 1;
    END IF;

    -- game_wallet: keep highest gold/j or latest updated_at per student_id
    IF to_regclass('game.game_wallet') IS NOT NULL THEN
        DELETE FROM game.game_wallet w
        USING (
            SELECT wallet_id,
                   ROW_NUMBER() OVER (
                       PARTITION BY student_id
                       ORDER BY updated_at DESC, gold_g DESC, wallet_id ASC
                   ) AS rn
            FROM game.game_wallet
        ) d
        WHERE w.wallet_id = d.wallet_id AND d.rn > 1;
    END IF;

    -- game_parent_policy: keep latest updated_at per student_id
    IF to_regclass('game.game_parent_policy') IS NOT NULL THEN
        DELETE FROM game.game_parent_policy p
        USING (
            SELECT ctid AS row_ctid,
                   ROW_NUMBER() OVER (
                       PARTITION BY student_id
                       ORDER BY updated_at DESC, ctid ASC
                   ) AS rn
            FROM game.game_parent_policy
        ) d
        WHERE p.ctid = d.row_ctid AND d.rn > 1;
    END IF;

    -- game_reward_ledger: keep earliest per (student_id, operation_key)
    IF to_regclass('game.game_reward_ledger') IS NOT NULL THEN
        DELETE FROM game.game_reward_ledger l
        USING (
            SELECT ledger_id,
                   ROW_NUMBER() OVER (
                       PARTITION BY student_id, operation_key
                       ORDER BY created_at ASC, ledger_id ASC
                   ) AS rn
            FROM game.game_reward_ledger
        ) d
        WHERE l.ledger_id = d.ledger_id AND d.rn > 1;
    END IF;

    -- game_mission_day: keep row with most slots / latest updated_at per (student_id, business_date, mission_group)
    IF to_regclass('game.game_mission_day') IS NOT NULL THEN
        DELETE FROM game.game_mission_day m
        USING (
            SELECT mission_day_id,
                   ROW_NUMBER() OVER (
                       PARTITION BY student_id, business_date, mission_group
                       ORDER BY jsonb_array_length(slots) DESC, updated_at DESC, mission_day_id ASC
                   ) AS rn
            FROM game.game_mission_day
        ) d
        WHERE m.mission_day_id = d.mission_day_id AND d.rn > 1;
    END IF;

    -- game_attendance_entitlement: keep earliest per (student_id, original_session_id)
    IF to_regclass('game.game_attendance_entitlement') IS NOT NULL THEN
        DELETE FROM game.game_attendance_entitlement e
        USING (
            SELECT entitlement_id,
                   ROW_NUMBER() OVER (
                       PARTITION BY student_id, original_session_id
                       ORDER BY created_at ASC, entitlement_id ASC
                   ) AS rn
            FROM game.game_attendance_entitlement
        ) d
        WHERE e.entitlement_id = d.entitlement_id AND d.rn > 1;
    END IF;

    -- game_gameplay_lease: keep latest per (student_id, local_date)
    IF to_regclass('game.game_gameplay_lease') IS NOT NULL THEN
        DELETE FROM game.game_gameplay_lease l
        USING (
            SELECT lease_id,
                   ROW_NUMBER() OVER (
                       PARTITION BY student_id, local_date
                       ORDER BY lease_id DESC
                   ) AS rn
            FROM game.game_gameplay_lease
        ) d
        WHERE l.lease_id = d.lease_id AND d.rn > 1;
    END IF;

    -- game_assessment_evidence: keep earliest per (student_id, session_ref)
    IF to_regclass('game.game_assessment_evidence') IS NOT NULL THEN
        DELETE FROM game.game_assessment_evidence a
        USING (
            SELECT evidence_id,
                   ROW_NUMBER() OVER (
                       PARTITION BY student_id, session_ref
                       ORDER BY measured_at ASC, evidence_id ASC
                   ) AS rn
            FROM game.game_assessment_evidence
            WHERE session_ref IS NOT NULL
        ) d
        WHERE a.evidence_id = d.evidence_id AND d.rn > 1;
    END IF;

    -- game_quiz_review_queue: keep latest per (student_id, question_id)
    IF to_regclass('game.game_quiz_review_queue') IS NOT NULL THEN
        DELETE FROM game.game_quiz_review_queue q
        USING (
            SELECT review_id,
                   ROW_NUMBER() OVER (
                       PARTITION BY student_id, question_id
                       ORDER BY last_wrong_at DESC, created_at DESC, review_id ASC
                   ) AS rn
            FROM game.game_quiz_review_queue
        ) d
        WHERE q.review_id = d.review_id AND d.rn > 1;
    END IF;

    -- game_activity_record: keep earliest per (student_id, activity_type, idempotency_key)
    IF to_regclass('game.game_activity_record') IS NOT NULL THEN
        DELETE FROM game.game_activity_record r
        USING (
            SELECT record_id,
                   ROW_NUMBER() OVER (
                       PARTITION BY student_id, activity_type, idempotency_key
                       ORDER BY started_at ASC, record_id ASC
                   ) AS rn
            FROM game.game_activity_record
            WHERE idempotency_key IS NOT NULL
        ) d
        WHERE r.record_id = d.record_id AND d.rn > 1;
    END IF;

    -- game_content_catalog: prefer global (tenant_id IS NULL) or latest updated_at per (code, content_version)
    IF to_regclass('game.game_content_catalog') IS NOT NULL THEN
        DELETE FROM game.game_content_catalog c
        USING (
            SELECT content_id,
                   ROW_NUMBER() OVER (
                       PARTITION BY code, content_version
                       ORDER BY CASE WHEN tenant_id IS NULL THEN 0 ELSE 1 END ASC, updated_at DESC, content_id ASC
                   ) AS rn
            FROM game.game_content_catalog
            WHERE content_type = 'MISSION_TEMPLATE' AND code IS NOT NULL
        ) d
        WHERE c.content_id = d.content_id AND d.rn > 1;
    END IF;
END $$;

-- ----------------------------------------------------------------------------
-- Drop tenant-scoped constraints & indexes, drop tenant_id, add global constraints
-- ----------------------------------------------------------------------------

-- 1) game_player
ALTER TABLE game.game_player DROP CONSTRAINT IF EXISTS uk_game_player_tenant_student;
DROP INDEX IF EXISTS game.idx_game_player_leaderboard;
ALTER TABLE game.game_player DROP COLUMN IF EXISTS tenant_id;
ALTER TABLE game.game_player ADD CONSTRAINT uk_game_player_student UNIQUE (student_id);
CREATE INDEX IF NOT EXISTS idx_game_player_leaderboard
    ON game.game_player (account_level DESC, account_xp DESC);

-- 2) game_player_stats
ALTER TABLE game.game_player_stats DROP CONSTRAINT IF EXISTS uk_game_player_stats_tenant_student;
ALTER TABLE game.game_player_stats DROP COLUMN IF EXISTS tenant_id;
ALTER TABLE game.game_player_stats ADD CONSTRAINT uk_game_player_stats_student UNIQUE (student_id);

-- 3) game_wallet
ALTER TABLE game.game_wallet DROP CONSTRAINT IF EXISTS uk_game_wallet;
ALTER TABLE game.game_wallet DROP COLUMN IF EXISTS tenant_id;
ALTER TABLE game.game_wallet ADD CONSTRAINT uk_game_wallet_student UNIQUE (student_id);

-- 5) game_reward_ledger
ALTER TABLE game.game_reward_ledger DROP CONSTRAINT IF EXISTS uk_game_reward_ledger_operation;
DROP INDEX IF EXISTS game.idx_game_reward_ledger_student_created;
ALTER TABLE game.game_reward_ledger DROP COLUMN IF EXISTS tenant_id;
ALTER TABLE game.game_reward_ledger ADD CONSTRAINT uk_game_reward_ledger_operation UNIQUE (student_id, operation_key);
CREATE INDEX IF NOT EXISTS idx_game_reward_ledger_student_created
    ON game.game_reward_ledger (student_id, created_at DESC);

-- 6) game_play_session
DROP INDEX IF EXISTS game.idx_game_play_session_student_type_status;
ALTER TABLE game.game_play_session DROP COLUMN IF EXISTS tenant_id;
CREATE INDEX IF NOT EXISTS idx_game_play_session_student_type_status
    ON game.game_play_session (student_id, session_type, status);

-- 7) game_play_event
DROP INDEX IF EXISTS game.idx_game_play_event_tenant_session;
ALTER TABLE game.game_play_event DROP COLUMN IF EXISTS tenant_id;
CREATE INDEX IF NOT EXISTS idx_game_play_event_session
    ON game.game_play_event (session_id);

-- 8) game_content_catalog
ALTER TABLE game.game_content_catalog DROP CONSTRAINT IF EXISTS chk_game_content_center_tenant;
DROP INDEX IF EXISTS game.uk_game_content_template_global;
DROP INDEX IF EXISTS game.uk_game_content_template_tenant;
ALTER TABLE game.game_content_catalog DROP COLUMN IF EXISTS tenant_id;
CREATE UNIQUE INDEX IF NOT EXISTS uk_game_content_template_code_ver
    ON game.game_content_catalog (code, content_version)
    WHERE content_type = 'MISSION_TEMPLATE' AND code IS NOT NULL;

-- 9) game_mission_day
ALTER TABLE game.game_mission_day DROP CONSTRAINT IF EXISTS uk_game_mission_day_student_date_group;
DROP INDEX IF EXISTS game.idx_game_mission_day_student_date;
ALTER TABLE game.game_mission_day DROP COLUMN IF EXISTS tenant_id;
ALTER TABLE game.game_mission_day ADD CONSTRAINT uk_game_mission_day_student_date_group UNIQUE (student_id, business_date, mission_group);
CREATE INDEX IF NOT EXISTS idx_game_mission_day_student_date
    ON game.game_mission_day (student_id, business_date);

-- 10) game_activity_record
DROP INDEX IF EXISTS game.uk_game_activity_record_idempotency;
DROP INDEX IF EXISTS game.idx_game_activity_record_active_lease;
ALTER TABLE game.game_activity_record DROP COLUMN IF EXISTS tenant_id;
CREATE UNIQUE INDEX IF NOT EXISTS uk_game_activity_record_idempotency
    ON game.game_activity_record (student_id, activity_type, idempotency_key)
    WHERE idempotency_key IS NOT NULL;
CREATE INDEX IF NOT EXISTS idx_game_activity_record_active_lease
    ON game.game_activity_record (student_id, slot_id, status)
    WHERE activity_type = 'MISSION';

-- 11) game_assessment_evidence
ALTER TABLE game.game_assessment_evidence DROP CONSTRAINT IF EXISTS uk_game_evidence_ref;
ALTER TABLE game.game_assessment_evidence DROP COLUMN IF EXISTS tenant_id;
CREATE UNIQUE INDEX IF NOT EXISTS uk_game_evidence_ref
    ON game.game_assessment_evidence (student_id, session_ref)
    WHERE session_ref IS NOT NULL;

-- 12) game_attendance_entitlement
ALTER TABLE game.game_attendance_entitlement DROP CONSTRAINT IF EXISTS uk_game_attendance_entitlement;
ALTER TABLE game.game_attendance_entitlement DROP COLUMN IF EXISTS tenant_id;
ALTER TABLE game.game_attendance_entitlement ADD CONSTRAINT uk_game_attendance_entitlement UNIQUE (student_id, original_session_id);

-- 13) game_gameplay_lease
ALTER TABLE game.game_gameplay_lease DROP CONSTRAINT IF EXISTS uk_game_lease_day;
ALTER TABLE game.game_gameplay_lease DROP COLUMN IF EXISTS tenant_id;
ALTER TABLE game.game_gameplay_lease ADD CONSTRAINT uk_game_lease_day UNIQUE (student_id, local_date);

-- 14) game_parent_policy
ALTER TABLE game.game_parent_policy DROP CONSTRAINT IF EXISTS uk_game_parent_policy;
ALTER TABLE game.game_parent_policy DROP COLUMN IF EXISTS tenant_id;
ALTER TABLE game.game_parent_policy ADD CONSTRAINT uk_game_parent_policy UNIQUE (student_id);

-- 15) game_quiz_review_queue
ALTER TABLE game.game_quiz_review_queue DROP CONSTRAINT IF EXISTS uk_game_v7_quiz_review_student_question;
ALTER TABLE game.game_quiz_review_queue DROP CONSTRAINT IF EXISTS uk_game_quiz_review_student_question;
ALTER TABLE game.game_quiz_review_queue DROP COLUMN IF EXISTS tenant_id;
ALTER TABLE game.game_quiz_review_queue ADD CONSTRAINT uk_game_quiz_review_student_question UNIQUE (student_id, question_id);
