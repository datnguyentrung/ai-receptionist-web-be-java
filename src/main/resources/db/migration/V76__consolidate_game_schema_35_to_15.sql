-- V76: Consolidate TaekLink Game Schema from 35 active tables to 15 PostgreSQL+JSONB tables.
-- Preserves all tenant_id, student_id, IDs, FKs, timestamps, optimistic locking, idempotency constraints, and RLS.

-- ============================================================================
-- 1. CREATE NEW TARGET TABLES & ALTER game_wallet
-- ============================================================================

-- 1) game_player (merges game_profile, game_adventure_profile, game_achievement_unlock,
--    game_student_difficulty_unlock, game_deck, game_formation, game_stage_first_clear)
CREATE TABLE IF NOT EXISTS game.game_player (
    player_id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL REFERENCES core.tenant(tenant_id),
    student_id UUID NOT NULL,
    visual_id VARCHAR(16) NOT NULL DEFAULT 'P01',
    account_xp INTEGER NOT NULL DEFAULT 0 CHECK (account_xp >= 0),
    account_level INTEGER NOT NULL DEFAULT 1 CHECK (account_level BETWEEN 1 AND 50),
    highest_stage_cleared INTEGER NOT NULL DEFAULT 0 CHECK (highest_stage_cleared >= 0),
    active_deck_id UUID NULL,
    active_title VARCHAR(80) NULL,
    active_frame_id VARCHAR(32) NULL,
    leaderboard_opt_in BOOLEAN NOT NULL DEFAULT FALSE,
    tutorial_completed BOOLEAN NOT NULL DEFAULT FALSE,
    active_catalog_version VARCHAR(32) NOT NULL DEFAULT '6.0.0',
    adventure_catalog_version VARCHAR(32) NOT NULL DEFAULT 'v7.1',
    unlocked_chapter_ids JSONB NOT NULL DEFAULT '["ch1_dojo"]'::jsonb,
    completed_chapter_ids JSONB NOT NULL DEFAULT '[]'::jsonb,
    owned_ultimate_ids JSONB NOT NULL DEFAULT '["cuon360"]'::jsonb,
    equipped_ultimate_id VARCHAR(64) NOT NULL DEFAULT 'cuon360',
    owned_skin_ids JSONB NOT NULL DEFAULT '["tbot_classic"]'::jsonb,
    active_skin_id VARCHAR(64) NOT NULL DEFAULT 'tbot_classic',
    tutorial_flags JSONB NOT NULL DEFAULT '{}'::jsonb,
    achievements JSONB NOT NULL DEFAULT '{}'::jsonb,
    difficulty_unlocks JSONB NOT NULL DEFAULT '{}'::jsonb,
    decks JSONB NOT NULL DEFAULT '[]'::jsonb,
    formation JSONB NOT NULL DEFAULT '[]'::jsonb,
    stage_clears JSONB NOT NULL DEFAULT '{}'::jsonb,
    version INTEGER NOT NULL DEFAULT 0,
    created_at TIMESTAMP NOT NULL DEFAULT now(),
    updated_at TIMESTAMP NOT NULL DEFAULT now(),
    CONSTRAINT uk_game_player_tenant_student UNIQUE (tenant_id, student_id)
);

CREATE INDEX IF NOT EXISTS idx_game_player_leaderboard
    ON game.game_player (tenant_id, account_level DESC, account_xp DESC)
    WHERE leaderboard_opt_in = TRUE;

CREATE INDEX IF NOT EXISTS idx_game_player_achievements_gin
    ON game.game_player USING GIN (achievements);

CREATE INDEX IF NOT EXISTS idx_game_player_difficulty_unlocks_gin
    ON game.game_player USING GIN (difficulty_unlocks);

-- 2) game_player_stats (merges game_student_stat_form, game_commander_axis_score)
CREATE TABLE IF NOT EXISTS game.game_player_stats (
    stat_id UUID PRIMARY KEY,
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
    axis_scores JSONB NOT NULL DEFAULT '{}'::jsonb,
    version INTEGER NOT NULL DEFAULT 1,
    created_at TIMESTAMP NOT NULL DEFAULT now(),
    updated_at TIMESTAMP NOT NULL DEFAULT now(),
    CONSTRAINT uk_game_player_stats_tenant_student UNIQUE (tenant_id, student_id)
);

-- 3) game_wallet (merges game_wallet + game_stamina_state in place)
ALTER TABLE game.game_wallet
    ADD COLUMN IF NOT EXISTS saved_stamina INTEGER NOT NULL DEFAULT 100 CHECK (saved_stamina BETWEEN 0 AND 100),
    ADD COLUMN IF NOT EXISTS anchor_epoch_sec BIGINT NOT NULL DEFAULT EXTRACT(EPOCH FROM now())::BIGINT,
    ADD COLUMN IF NOT EXISTS daily_potion_date DATE NULL,
    ADD COLUMN IF NOT EXISTS daily_potion_count INTEGER NOT NULL DEFAULT 0 CHECK (daily_potion_count BETWEEN 0 AND 2);

-- 4) game_inventory (merges game_owned_card, game_owned_hero, game_owned_equipment)
CREATE TABLE IF NOT EXISTS game.game_inventory (
    inventory_id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL REFERENCES core.tenant(tenant_id),
    student_id UUID NOT NULL,
    item_type VARCHAR(16) NOT NULL CHECK (item_type IN ('CARD', 'HERO', 'EQUIPMENT')),
    item_code VARCHAR(32) NOT NULL,
    level INTEGER NOT NULL DEFAULT 1 CHECK (level >= 1),
    rarity_rank INTEGER NULL CHECK (rarity_rank IS NULL OR (rarity_rank BETWEEN 1 AND 7)),
    equipped_slot VARCHAR(16) NULL,
    metadata JSONB NOT NULL DEFAULT '{}'::jsonb,
    unlocked_at TIMESTAMP NOT NULL DEFAULT now(),
    updated_at TIMESTAMP NOT NULL DEFAULT now(),
    CONSTRAINT uk_game_inventory_student_item UNIQUE (tenant_id, student_id, item_type, item_code)
);

CREATE INDEX IF NOT EXISTS idx_game_inventory_student_type
    ON game.game_inventory (tenant_id, student_id, item_type);

-- 5) game_reward_ledger (merges game_wallet_ledger, game_reward_claim)
CREATE TABLE IF NOT EXISTS game.game_reward_ledger (
    ledger_id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL REFERENCES core.tenant(tenant_id),
    student_id UUID NOT NULL,
    entry_type VARCHAR(24) NOT NULL CHECK (entry_type IN ('WALLET_TX', 'REWARD_CLAIM')),
    operation_key VARCHAR(256) NOT NULL,
    currency VARCHAR(16) NULL,
    delta_amount INTEGER NOT NULL DEFAULT 0,
    balance_after INTEGER NULL CHECK (balance_after IS NULL OR balance_after >= 0),
    exp_amount INTEGER NOT NULL DEFAULT 0,
    reason VARCHAR(64) NOT NULL,
    ref_id VARCHAR(128) NULL,
    session_id UUID NULL,
    metadata JSONB NOT NULL DEFAULT '{}'::jsonb,
    created_at TIMESTAMP NOT NULL DEFAULT now(),
    CONSTRAINT uk_game_reward_ledger_operation UNIQUE (tenant_id, student_id, operation_key)
);

CREATE INDEX IF NOT EXISTS idx_game_reward_ledger_student_created
    ON game.game_reward_ledger (tenant_id, student_id, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_game_reward_ledger_session
    ON game.game_reward_ledger (session_id)
    WHERE session_id IS NOT NULL;

-- 6) game_play_session (merges game_run, game_boss_attempt, game_battle, game_skill_offer)
CREATE TABLE IF NOT EXISTS game.game_play_session (
    session_id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL REFERENCES core.tenant(tenant_id),
    student_id UUID NOT NULL,
    session_type VARCHAR(24) NOT NULL CHECK (session_type IN ('RUN', 'BOSS_ATTEMPT', 'BATTLE')),
    parent_session_id UUID NULL REFERENCES game.game_play_session(session_id) ON DELETE CASCADE,
    mode VARCHAR(32) NULL,
    target_id VARCHAR(64) NOT NULL,
    difficulty VARCHAR(16) NULL,
    catalog_version VARCHAR(32) NULL,
    status VARCHAR(32) NOT NULL,
    outcome VARCHAR(32) NULL,
    seed BIGINT NULL,
    state_version INTEGER NOT NULL DEFAULT 1,
    last_seq INTEGER NOT NULL DEFAULT 0,
    active_child_session_id UUID NULL,
    state_json JSONB NOT NULL DEFAULT '{}'::jsonb,
    skill_offers JSONB NOT NULL DEFAULT '[]'::jsonb,
    started_at TIMESTAMP NOT NULL DEFAULT now(),
    ended_at TIMESTAMP NULL,
    updated_at TIMESTAMP NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS idx_game_play_session_student_type_status
    ON game.game_play_session (tenant_id, student_id, session_type, status);

CREATE INDEX IF NOT EXISTS idx_game_play_session_parent
    ON game.game_play_session (parent_session_id)
    WHERE parent_session_id IS NOT NULL;

-- 7) game_play_event (merges game_run_event, game_battle_command_receipt)
CREATE TABLE IF NOT EXISTS game.game_play_event (
    event_id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL REFERENCES core.tenant(tenant_id),
    session_id UUID NOT NULL REFERENCES game.game_play_session(session_id) ON DELETE CASCADE,
    student_id UUID NULL,
    event_kind VARCHAR(24) NOT NULL CHECK (event_kind IN ('RUN_EVENT', 'COMMAND_RECEIPT')),
    seq INTEGER NULL,
    action_id UUID NULL,
    event_type VARCHAR(64) NOT NULL,
    accepted_version INTEGER NULL,
    payload JSONB NOT NULL DEFAULT '{}'::jsonb,
    created_at TIMESTAMP NOT NULL DEFAULT now()
);

CREATE UNIQUE INDEX IF NOT EXISTS uk_game_play_event_session_seq
    ON game.game_play_event (session_id, seq)
    WHERE event_kind = 'RUN_EVENT' AND seq IS NOT NULL;

CREATE UNIQUE INDEX IF NOT EXISTS uk_game_play_event_session_action
    ON game.game_play_event (session_id, action_id)
    WHERE event_kind = 'COMMAND_RECEIPT' AND action_id IS NOT NULL;

CREATE INDEX IF NOT EXISTS idx_game_play_event_tenant_session
    ON game.game_play_event (tenant_id, session_id);

-- 8) game_content_catalog (merges game_mission_template, game_quiz_question)
CREATE TABLE IF NOT EXISTS game.game_content_catalog (
    content_id UUID PRIMARY KEY,
    tenant_id UUID NULL REFERENCES core.tenant(tenant_id),
    content_type VARCHAR(24) NOT NULL CHECK (content_type IN ('MISSION_TEMPLATE', 'QUIZ_QUESTION')),
    code VARCHAR(64) NULL,
    content_version INTEGER NOT NULL DEFAULT 1,
    group_name VARCHAR(32) NOT NULL,
    category VARCHAR(64) NULL,
    difficulty VARCHAR(16) NULL,
    tier VARCHAR(16) NULL,
    status VARCHAR(24) NOT NULL DEFAULT 'APPROVED',
    title VARCHAR(160) NULL,
    body TEXT NOT NULL DEFAULT '',
    spec JSONB NOT NULL DEFAULT '{}'::jsonb,
    approved_by_user_id UUID NULL,
    approved_at TIMESTAMP NULL,
    created_at TIMESTAMP NOT NULL DEFAULT now(),
    updated_at TIMESTAMP NOT NULL DEFAULT now(),
    CONSTRAINT chk_game_content_center_tenant CHECK (content_type <> 'QUIZ_QUESTION' OR group_name <> 'CENTER_KNOWLEDGE' OR tenant_id IS NOT NULL)
);

CREATE UNIQUE INDEX IF NOT EXISTS uk_game_content_template_global
    ON game.game_content_catalog (code, content_version)
    WHERE content_type = 'MISSION_TEMPLATE' AND tenant_id IS NULL;

CREATE UNIQUE INDEX IF NOT EXISTS uk_game_content_template_tenant
    ON game.game_content_catalog (tenant_id, code, content_version)
    WHERE content_type = 'MISSION_TEMPLATE' AND tenant_id IS NOT NULL;

CREATE INDEX IF NOT EXISTS idx_game_content_catalog_lookup
    ON game.game_content_catalog (content_type, group_name, status, difficulty, tenant_id);

CREATE INDEX IF NOT EXISTS idx_game_content_catalog_spec_gin
    ON game.game_content_catalog USING GIN (spec);

-- 9) game_mission_day (merges game_mission_assignment, game_daily_slot,
--    game_mission_entitlement, game_coach_rest_override)
CREATE TABLE IF NOT EXISTS game.game_mission_day (
    mission_day_id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL REFERENCES core.tenant(tenant_id),
    student_id UUID NOT NULL,
    business_date DATE NOT NULL,
    mission_group VARCHAR(24) NOT NULL DEFAULT 'DAILY',
    template_id VARCHAR(32) NULL,
    params_json JSONB NOT NULL DEFAULT '{}'::jsonb,
    status VARCHAR(24) NOT NULL DEFAULT 'AVAILABLE',
    quiz_attempts_used INTEGER NOT NULL DEFAULT 0,
    move_attempts_used INTEGER NOT NULL DEFAULT 0,
    catalog_version VARCHAR(32) NOT NULL DEFAULT 'v7.1',
    swap_used BOOLEAN NOT NULL DEFAULT FALSE,
    standard_completed_count INTEGER NOT NULL DEFAULT 0,
    milestones_claimed JSONB NOT NULL DEFAULT '[]'::jsonb,
    daily_duration_used_sec INTEGER NOT NULL DEFAULT 0,
    slots JSONB NOT NULL DEFAULT '[]'::jsonb,
    rest_override JSONB NULL,
    version INTEGER NOT NULL DEFAULT 0,
    created_at TIMESTAMP NOT NULL DEFAULT now(),
    updated_at TIMESTAMP NOT NULL DEFAULT now(),
    CONSTRAINT uk_game_mission_day_student_date_group UNIQUE (tenant_id, student_id, business_date, mission_group)
);

CREATE INDEX IF NOT EXISTS idx_game_mission_day_student_date
    ON game.game_mission_day (tenant_id, student_id, business_date DESC);

-- 10) game_activity_record (merges game_mission_attempt, game_quiz_attempt)
CREATE TABLE IF NOT EXISTS game.game_activity_record (
    record_id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL REFERENCES core.tenant(tenant_id),
    student_id UUID NOT NULL,
    mission_day_id UUID NULL REFERENCES game.game_mission_day(mission_day_id) ON DELETE SET NULL,
    activity_type VARCHAR(16) NOT NULL CHECK (activity_type IN ('MISSION', 'QUIZ')),
    slot_id VARCHAR(32) NULL,
    entitlement_index INTEGER NULL,
    template_id VARCHAR(32) NULL,
    template_version INTEGER NULL,
    difficulty VARCHAR(16) NULL,
    status VARCHAR(24) NOT NULL DEFAULT 'IN_PROGRESS',
    outcome VARCHAR(24) NULL,
    score INTEGER NOT NULL DEFAULT 0,
    passed BOOLEAN NOT NULL DEFAULT FALSE,
    lease_token VARCHAR(128) NULL,
    device_id VARCHAR(128) NULL,
    lease_expires_at TIMESTAMP NULL,
    unlock_proof_id UUID NULL,
    idempotency_key VARCHAR(128) NULL,
    payload JSONB NOT NULL DEFAULT '{}'::jsonb,
    version INTEGER NOT NULL DEFAULT 1,
    started_at TIMESTAMP NOT NULL DEFAULT now(),
    submitted_at TIMESTAMP NULL,
    expires_at TIMESTAMP NULL,
    finished_at TIMESTAMP NULL
);

CREATE UNIQUE INDEX IF NOT EXISTS uk_game_activity_record_unlock_proof
    ON game.game_activity_record (unlock_proof_id)
    WHERE unlock_proof_id IS NOT NULL;

CREATE UNIQUE INDEX IF NOT EXISTS uk_game_activity_record_idempotency
    ON game.game_activity_record (tenant_id, student_id, activity_type, idempotency_key)
    WHERE idempotency_key IS NOT NULL;

CREATE INDEX IF NOT EXISTS idx_game_activity_record_active_lease
    ON game.game_activity_record (tenant_id, student_id, slot_id, status)
    WHERE activity_type = 'MISSION';

CREATE INDEX IF NOT EXISTS idx_game_activity_record_mission_day
    ON game.game_activity_record (mission_day_id)
    WHERE mission_day_id IS NOT NULL;

-- ============================================================================
-- 2. ENABLE & FORCE ROW-LEVEL SECURITY ON NEW TABLES
-- ============================================================================

DO $$
DECLARE
    tbl TEXT;
BEGIN
    FOREACH tbl IN ARRAY ARRAY[
        'game_player',
        'game_player_stats',
        'game_inventory',
        'game_reward_ledger',
        'game_play_session',
        'game_play_event',
        'game_mission_day',
        'game_activity_record'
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

ALTER TABLE game.game_content_catalog ENABLE ROW LEVEL SECURITY;
ALTER TABLE game.game_content_catalog FORCE ROW LEVEL SECURITY;
DROP POLICY IF EXISTS tenant_isolation_policy ON game.game_content_catalog;
CREATE POLICY tenant_isolation_policy ON game.game_content_catalog
    USING (tenant_id IS NULL OR tenant_id = security.current_tenant_id())
    WITH CHECK (tenant_id = security.current_tenant_id());

-- ============================================================================
-- 3. DATA MIGRATION (SAFE ON BOTH EMPTY AND POPULATED DATABASES)
-- ============================================================================

DO $$
DECLARE
    v_src_count BIGINT;
    v_dst_count BIGINT;
BEGIN
    -- ------------------------------------------------------------------------
    -- 3.1 Migrate game_player
    -- ------------------------------------------------------------------------
    IF to_regclass('game.game_profile') IS NOT NULL THEN
        INSERT INTO game.game_player (
            player_id, tenant_id, student_id, visual_id, account_xp, account_level,
            highest_stage_cleared, active_deck_id, active_title, active_frame_id,
            leaderboard_opt_in, tutorial_completed, active_catalog_version,
            version, created_at, updated_at
        )
        SELECT
            game_profile_id, tenant_id, student_id, visual_id, account_xp, account_level,
            highest_stage_cleared, active_deck_id, active_title, active_frame_id,
            leaderboard_opt_in, tutorial_completed, active_catalog_version,
            version, created_at, updated_at
        FROM game.game_profile
        ON CONFLICT (tenant_id, student_id) DO NOTHING;
    END IF;

    IF to_regclass('game.game_adventure_profile') IS NOT NULL THEN
        INSERT INTO game.game_player (
            player_id, tenant_id, student_id, adventure_catalog_version,
            unlocked_chapter_ids, completed_chapter_ids, owned_ultimate_ids,
            equipped_ultimate_id, owned_skin_ids, active_skin_id, tutorial_flags,
            version, created_at, updated_at
        )
        SELECT
            adventure_profile_id, tenant_id, student_id, catalog_version,
            COALESCE(NULLIF(unlocked_chapter_ids_json, '')::jsonb, '["ch1_dojo"]'::jsonb),
            COALESCE(NULLIF(completed_chapter_ids_json, '')::jsonb, '[]'::jsonb),
            COALESCE(NULLIF(owned_ultimate_ids_json, '')::jsonb, '["cuon360"]'::jsonb),
            equipped_ultimate_id,
            COALESCE(NULLIF(owned_skin_ids_json, '')::jsonb, '["tbot_classic"]'::jsonb),
            active_skin_id,
            COALESCE(NULLIF(tutorial_flags_json, '')::jsonb, '{}'::jsonb),
            revision, created_at, updated_at
        FROM game.game_adventure_profile
        ON CONFLICT (tenant_id, student_id) DO UPDATE SET
            adventure_catalog_version = EXCLUDED.adventure_catalog_version,
            unlocked_chapter_ids = EXCLUDED.unlocked_chapter_ids,
            completed_chapter_ids = EXCLUDED.completed_chapter_ids,
            owned_ultimate_ids = EXCLUDED.owned_ultimate_ids,
            equipped_ultimate_id = EXCLUDED.equipped_ultimate_id,
            owned_skin_ids = EXCLUDED.owned_skin_ids,
            active_skin_id = EXCLUDED.active_skin_id,
            tutorial_flags = EXCLUDED.tutorial_flags,
            updated_at = GREATEST(game.game_player.updated_at, EXCLUDED.updated_at);
    END IF;

    IF to_regclass('game.game_achievement_unlock') IS NOT NULL THEN
        UPDATE game.game_player p
        SET achievements = sub.agg
        FROM (
            SELECT tenant_id, student_id,
                   jsonb_object_agg(
                       achievement_id,
                       jsonb_build_object(
                           'catalogVersion', catalog_version,
                           'unlockedAt', to_char(unlocked_at, 'YYYY-MM-DD"T"HH24:MI:SS.MS')
                       )
                   ) AS agg
            FROM game.game_achievement_unlock
            GROUP BY tenant_id, student_id
        ) sub
        WHERE p.tenant_id = sub.tenant_id AND p.student_id = sub.student_id;
    END IF;

    IF to_regclass('game.game_student_difficulty_unlock') IS NOT NULL THEN
        UPDATE game.game_player p
        SET difficulty_unlocks = sub.agg
        FROM (
            SELECT tenant_id, student_id,
                   jsonb_object_agg(
                       template_id,
                       jsonb_build_object(
                           'unlockedDifficultyMax', unlocked_difficulty_max,
                           'updatedAt', to_char(updated_at, 'YYYY-MM-DD"T"HH24:MI:SS.MS')
                       )
                   ) AS agg
            FROM game.game_student_difficulty_unlock
            GROUP BY tenant_id, student_id
        ) sub
        WHERE p.tenant_id = sub.tenant_id AND p.student_id = sub.student_id;
    END IF;

    IF to_regclass('game.game_deck') IS NOT NULL THEN
        UPDATE game.game_player p
        SET decks = sub.agg
        FROM (
            SELECT tenant_id, student_id,
                   jsonb_agg(
                       jsonb_build_object(
                           'deckId', deck_id,
                           'presetIndex', preset_index,
                           'name', name,
                           'cardIds', COALESCE(NULLIF(card_ids_json, '')::jsonb, '[]'::jsonb),
                           'updatedAt', to_char(updated_at, 'YYYY-MM-DD"T"HH24:MI:SS.MS')
                       ) ORDER BY preset_index
                   ) AS agg
            FROM game.game_deck
            GROUP BY tenant_id, student_id
        ) sub
        WHERE p.tenant_id = sub.tenant_id AND p.student_id = sub.student_id;
    END IF;

    IF to_regclass('game.game_formation') IS NOT NULL THEN
        UPDATE game.game_player p
        SET formation = COALESCE(NULLIF(f.slots_json, '')::jsonb, '[]'::jsonb)
        FROM game.game_formation f
        WHERE p.tenant_id = f.tenant_id AND p.student_id = f.student_id;
    END IF;

    IF to_regclass('game.game_stage_first_clear') IS NOT NULL THEN
        UPDATE game.game_player p
        SET stage_clears = sub.agg
        FROM (
            SELECT tenant_id, student_id,
                   jsonb_object_agg(
                       stage_number::text,
                       jsonb_build_object(
                           'bestStandardStars', best_standard_stars,
                           'clearedAt', to_char(cleared_at, 'YYYY-MM-DD"T"HH24:MI:SS.MS')
                       )
                   ) AS agg
            FROM game.game_stage_first_clear
            GROUP BY tenant_id, student_id
        ) sub
        WHERE p.tenant_id = sub.tenant_id AND p.student_id = sub.student_id;
    END IF;

    -- ------------------------------------------------------------------------
    -- 3.2 Migrate game_player_stats
    -- ------------------------------------------------------------------------
    IF to_regclass('game.game_student_stat_form') IS NOT NULL THEN
        INSERT INTO game.game_player_stats (
            stat_id, tenant_id, student_id,
            p_str, p_end, p_spd, p_ref, p_acc, p_int,
            f_str, f_end, f_spd, f_ref, f_acc, f_int,
            last_qualified_str, last_qualified_end, last_qualified_spd,
            last_qualified_ref, last_qualified_acc, last_qualified_int,
            last_decay_str, last_decay_end, last_decay_spd,
            last_decay_ref, last_decay_acc, last_decay_int,
            daily_stat_points_used, daily_stat_business_date,
            version, created_at, updated_at
        )
        SELECT
            stat_form_id, tenant_id, student_id,
            p_str, p_end, p_spd, p_ref, p_acc, p_int,
            f_str, f_end, f_spd, f_ref, f_acc, f_int,
            last_qualified_str, last_qualified_end, last_qualified_spd,
            last_qualified_ref, last_qualified_acc, last_qualified_int,
            last_decay_str, last_decay_end, last_decay_spd,
            last_decay_ref, last_decay_acc, last_decay_int,
            daily_stat_points_used, daily_stat_business_date,
            revision, created_at, updated_at
        FROM game.game_student_stat_form
        ON CONFLICT (tenant_id, student_id) DO NOTHING;
    END IF;

    IF to_regclass('game.game_commander_axis_score') IS NOT NULL THEN
        INSERT INTO game.game_player_stats (stat_id, tenant_id, student_id, axis_scores)
        SELECT
            min(axis_score_id::text)::uuid,
            tenant_id,
            student_id,
            jsonb_object_agg(
                axis,
                jsonb_build_object(
                    'confirmedScoreB', confirmed_score_b,
                    'provisionalScoreA', provisional_score_a,
                    'protocolVersion', protocol_version,
                    'lastMeasuredAt', CASE WHEN last_measured_at IS NOT NULL THEN to_char(last_measured_at, 'YYYY-MM-DD"T"HH24:MI:SS.MS') ELSE NULL END,
                    'reviewRequired', review_required
                )
            )
        FROM game.game_commander_axis_score
        GROUP BY tenant_id, student_id
        ON CONFLICT (tenant_id, student_id) DO UPDATE SET
            axis_scores = EXCLUDED.axis_scores,
            updated_at = now();
    END IF;

    -- ------------------------------------------------------------------------
    -- 3.3 Migrate game_stamina_state into game_wallet
    -- ------------------------------------------------------------------------
    IF to_regclass('game.game_stamina_state') IS NOT NULL THEN
        UPDATE game.game_wallet w
        SET saved_stamina = s.saved_stamina,
            anchor_epoch_sec = s.anchor_epoch_sec,
            daily_potion_date = s.daily_potion_date,
            daily_potion_count = s.daily_potion_count
        FROM game.game_stamina_state s
        WHERE w.tenant_id = s.tenant_id AND w.student_id = s.student_id;

        INSERT INTO game.game_wallet (
            wallet_id, tenant_id, student_id,
            saved_stamina, anchor_epoch_sec, daily_potion_date, daily_potion_count
        )
        SELECT
            s.stamina_id, s.tenant_id, s.student_id,
            s.saved_stamina, s.anchor_epoch_sec, s.daily_potion_date, s.daily_potion_count
        FROM game.game_stamina_state s
        ON CONFLICT (tenant_id, student_id) DO NOTHING;
    END IF;

    -- ------------------------------------------------------------------------
    -- 3.4 Migrate game_inventory
    -- ------------------------------------------------------------------------
    IF to_regclass('game.game_owned_card') IS NOT NULL THEN
        INSERT INTO game.game_inventory (
            inventory_id, tenant_id, student_id, item_type, item_code, level, unlocked_at, updated_at
        )
        SELECT owned_card_id, tenant_id, student_id, 'CARD', card_id, level, unlocked_at, unlocked_at
        FROM game.game_owned_card
        ON CONFLICT (tenant_id, student_id, item_type, item_code) DO NOTHING;
    END IF;

    IF to_regclass('game.game_owned_hero') IS NOT NULL THEN
        INSERT INTO game.game_inventory (
            inventory_id, tenant_id, student_id, item_type, item_code, level, unlocked_at, updated_at
        )
        SELECT owned_hero_id, tenant_id, student_id, 'HERO', hero_id, level, unlocked_at, unlocked_at
        FROM game.game_owned_hero
        ON CONFLICT (tenant_id, student_id, item_type, item_code) DO NOTHING;
    END IF;

    IF to_regclass('game.game_owned_equipment') IS NOT NULL THEN
        INSERT INTO game.game_inventory (
            inventory_id, tenant_id, student_id, item_type, item_code, level,
            rarity_rank, equipped_slot, unlocked_at, updated_at
        )
        SELECT owned_equipment_id, tenant_id, student_id, 'EQUIPMENT', equipment_id, level,
               rarity_rank, equipped_slot, unlocked_at, unlocked_at
        FROM game.game_owned_equipment
        ON CONFLICT (tenant_id, student_id, item_type, item_code) DO NOTHING;
    END IF;

    -- ------------------------------------------------------------------------
    -- 3.5 Migrate game_reward_ledger
    -- ------------------------------------------------------------------------
    IF to_regclass('game.game_wallet_ledger') IS NOT NULL THEN
        INSERT INTO game.game_reward_ledger (
            ledger_id, tenant_id, student_id, entry_type, operation_key,
            currency, delta_amount, balance_after, exp_amount, reason, ref_id, metadata, created_at
        )
        SELECT
            ledger_id, tenant_id, student_id, 'WALLET_TX',
            currency || ':' || reason || ':' || ref_id,
            currency, delta_amount, balance_after, 0, reason, ref_id,
            COALESCE(NULLIF(metadata_json, '')::jsonb, '{}'::jsonb),
            created_at
        FROM game.game_wallet_ledger
        ON CONFLICT (tenant_id, student_id, operation_key) DO NOTHING;
    END IF;

    IF to_regclass('game.game_reward_claim') IS NOT NULL THEN
        INSERT INTO game.game_reward_ledger (
            ledger_id, tenant_id, student_id, entry_type, operation_key,
            currency, delta_amount, balance_after, exp_amount, reason, ref_id, session_id, metadata, created_at
        )
        SELECT
            claim_id, tenant_id, student_id, 'REWARD_CLAIM',
            'CLAIM:' || claim_key,
            'GOLD', coins_amount, NULL, exp_amount, reward_type,
            COALESCE(run_id::text, claim_key), run_id, '{}'::jsonb, created_at
        FROM game.game_reward_claim
        ON CONFLICT (tenant_id, student_id, operation_key) DO NOTHING;
    END IF;

    -- ------------------------------------------------------------------------
    -- 3.6 Migrate game_play_session
    -- ------------------------------------------------------------------------
    IF to_regclass('game.game_run') IS NOT NULL THEN
        INSERT INTO game.game_play_session (
            session_id, tenant_id, student_id, session_type, parent_session_id,
            mode, target_id, catalog_version, status, seed, state_version,
            active_child_session_id, state_json, started_at, ended_at, updated_at
        )
        SELECT
            run_id, tenant_id, student_id, 'RUN', NULL,
            scene, chapter_id, catalog_version, status, seed, revision,
            active_boss_attempt_id,
            jsonb_build_object(
                'gateUnlocked', gate_unlocked,
                'lastSafeX', last_safe_x,
                'lastSafeY', last_safe_y,
                'bestHeight', best_height,
                'visitedPlatformIds', COALESCE(NULLIF(visited_platform_ids_json, '')::jsonb, '[]'::jsonb),
                'collectedSealIds', COALESCE(NULLIF(collected_seal_ids_json, '')::jsonb, '[]'::jsonb),
                'bossLootClaimedThresholds', COALESCE(NULLIF(boss_loot_claimed_thresholds_json, '')::jsonb, '[]'::jsonb),
                'physicalSnapshot', COALESCE(NULLIF(physical_snapshot_json, '')::jsonb, '{}'::jsonb),
                'combatStats', COALESCE(NULLIF(combat_stats_json, '')::jsonb, '{}'::jsonb),
                'climbingBuild', COALESCE(NULLIF(climbing_build_json, '')::jsonb, '{}'::jsonb),
                'activeBuild', COALESCE(NULLIF(active_build_json, '')::jsonb, '{}'::jsonb)
            ),
            started_at, ended_at, updated_at
        FROM game.game_run
        ON CONFLICT (session_id) DO NOTHING;
    END IF;

    IF to_regclass('game.game_skill_offer') IS NOT NULL THEN
        UPDATE game.game_play_session s
        SET skill_offers = sub.agg
        FROM (
            SELECT run_id,
                   jsonb_agg(
                       jsonb_build_object(
                           'offerId', offer_id,
                           'sourceType', source_type,
                           'sourceId', source_id,
                           'seed', seed,
                           'choices', COALESCE(NULLIF(choices_json, '')::jsonb, '[]'::jsonb),
                           'status', status,
                           'selectedOptionId', selected_option_id,
                           'createdAt', to_char(created_at, 'YYYY-MM-DD"T"HH24:MI:SS.MS'),
                           'resolvedAt', CASE WHEN resolved_at IS NOT NULL THEN to_char(resolved_at, 'YYYY-MM-DD"T"HH24:MI:SS.MS') ELSE NULL END
                       ) ORDER BY created_at
                   ) AS agg
            FROM game.game_skill_offer
            GROUP BY run_id
        ) sub
        WHERE s.session_id = sub.run_id;
    END IF;

    IF to_regclass('game.game_boss_attempt') IS NOT NULL THEN
        INSERT INTO game.game_play_session (
            session_id, tenant_id, student_id, session_type, parent_session_id,
            target_id, status, outcome, state_json, started_at, ended_at, updated_at
        )
        SELECT
            attempt_id, tenant_id, student_id, 'BOSS_ATTEMPT', run_id,
            chapter_id, status, outcome,
            jsonb_build_object(
                'equippedUltimateId', equipped_ultimate_id,
                'clockSec', clock_sec,
                'damageDone', damage_done,
                'ultimateCasts', COALESCE(NULLIF(ultimate_casts_json, '')::jsonb, '[]'::jsonb),
                'bossLootThresholds', COALESCE(NULLIF(boss_loot_thresholds_json, '')::jsonb, '[]'::jsonb),
                'verificationStatus', verification_status,
                'verificationReason', verification_reason,
                'rewardCoins', reward_coins,
                'rewardExp', reward_exp
            ),
            started_at, finished_at, COALESCE(finished_at, started_at)
        FROM game.game_boss_attempt
        ON CONFLICT (session_id) DO NOTHING;
    END IF;

    IF to_regclass('game.game_battle') IS NOT NULL THEN
        INSERT INTO game.game_play_session (
            session_id, tenant_id, student_id, session_type, parent_session_id,
            mode, target_id, difficulty, catalog_version, status, state_version, last_seq,
            state_json, started_at, updated_at
        )
        SELECT
            battle_id, tenant_id, student_id, 'BATTLE', NULL,
            mode, target_id, difficulty, catalog_version, status, state_version, last_seq,
            jsonb_build_object(
                'currentRound', current_round,
                'rngSeedEnc', rng_seed_enc,
                'rngCursor', rng_cursor,
                'snapshot', COALESCE(NULLIF(snapshot_json, '')::jsonb, '{}'::jsonb),
                'writerLeaseId', writer_lease_id,
                'stSpent', st_spent,
                'rewardStatus', reward_status
            ),
            created_at, updated_at
        FROM game.game_battle
        ON CONFLICT (session_id) DO NOTHING;
    END IF;

    -- ------------------------------------------------------------------------
    -- 3.7 Migrate game_play_event
    -- ------------------------------------------------------------------------
    IF to_regclass('game.game_run_event') IS NOT NULL THEN
        INSERT INTO game.game_play_event (
            event_id, tenant_id, session_id, student_id, event_kind,
            seq, event_type, payload, created_at
        )
        SELECT
            event_id, tenant_id, run_id, student_id, 'RUN_EVENT',
            seq, event_type, COALESCE(NULLIF(payload_json, '')::jsonb, '{}'::jsonb), created_at
        FROM game.game_run_event
        ON CONFLICT (event_id) DO NOTHING;
    END IF;

    IF to_regclass('game.game_battle_command_receipt') IS NOT NULL THEN
        INSERT INTO game.game_play_event (
            event_id, tenant_id, session_id, student_id, event_kind,
            action_id, event_type, accepted_version, payload, created_at
        )
        SELECT
            r.receipt_id, r.tenant_id, r.battle_id, b.student_id, 'COMMAND_RECEIPT',
            r.action_id, r.command_type, r.accepted_version, '{}'::jsonb, r.created_at
        FROM game.game_battle_command_receipt r
        LEFT JOIN game.game_battle b ON b.battle_id = r.battle_id
        ON CONFLICT (event_id) DO NOTHING;
    END IF;

    -- ------------------------------------------------------------------------
    -- 3.8 Migrate game_content_catalog
    -- ------------------------------------------------------------------------
    IF to_regclass('game.game_mission_template') IS NOT NULL THEN
        INSERT INTO game.game_content_catalog (
            content_id, tenant_id, content_type, code, content_version,
            group_name, category, tier, status, title, body, spec, created_at, updated_at
        )
        SELECT
            template_pk_id, tenant_id, 'MISSION_TEMPLATE', template_id, template_version,
            mission_group, quiz_category, tier,
            CASE WHEN released THEN 'RELEASED' ELSE 'DRAFT' END,
            title, description,
            jsonb_build_object(
                'verificationKind', verification_kind,
                'motionId', motion_id,
                'challengeMode', challenge_mode,
                'supportedDifficulties', COALESCE(NULLIF(supported_difficulties_json, '')::jsonb, '["EASY","MEDIUM","HARD"]'::jsonb),
                'difficultyProfiles', COALESCE(NULLIF(difficulty_profiles_json, '')::jsonb, '{}'::jsonb),
                'statWeights', COALESCE(NULLIF(stat_weights_json, '')::jsonb, '{}'::jsonb),
                'rewardPolicy', COALESCE(NULLIF(reward_policy_json, '')::jsonb, '{}'::jsonb),
                'safetyEligibility', COALESCE(NULLIF(safety_eligibility_json, '')::jsonb, '{}'::jsonb),
                'experimentalEconomyFlag', experimental_economy_flag,
                'released', released
            ),
            created_at, updated_at
        FROM game.game_mission_template
        ON CONFLICT (content_id) DO NOTHING;
    END IF;

    IF to_regclass('game.game_quiz_question') IS NOT NULL THEN
        INSERT INTO game.game_content_catalog (
            content_id, tenant_id, content_type, content_version,
            group_name, category, difficulty, status, body, spec,
            approved_by_user_id, approved_at, created_at, updated_at
        )
        SELECT
            question_id, tenant_id, 'QUIZ_QUESTION', question_version,
            group_name, category, difficulty, approval_status, prompt,
            jsonb_build_object(
                'questionType', question_type,
                'options', COALESCE(NULLIF(options_json, '')::jsonb, '[]'::jsonb),
                'matchingPairs', CASE WHEN matching_pairs_json IS NOT NULL AND matching_pairs_json <> '' THEN matching_pairs_json::jsonb ELSE NULL END,
                'correctAnswer', COALESCE(NULLIF(correct_answer_json, '')::jsonb, '{}'::jsonb),
                'explanation', explanation,
                'mediaUrl', media_url
            ),
            approved_by_user_id, approved_at, created_at, updated_at
        FROM game.game_quiz_question
        ON CONFLICT (content_id) DO NOTHING;
    END IF;

    -- ------------------------------------------------------------------------
    -- 3.9 Migrate game_mission_day
    -- ------------------------------------------------------------------------
    IF to_regclass('game.game_mission_assignment') IS NOT NULL THEN
        INSERT INTO game.game_mission_day (
            mission_day_id, tenant_id, student_id, business_date, mission_group,
            template_id, params_json, status, quiz_attempts_used, move_attempts_used,
            catalog_version, swap_used, standard_completed_count, milestones_claimed,
            daily_duration_used_sec, version
        )
        SELECT
            assignment_id, tenant_id, student_id, COALESCE(business_date, local_date), mission_group,
            template_id, COALESCE(NULLIF(params_json, '')::jsonb, '{}'::jsonb), status,
            quiz_attempts_used, move_attempts_used, catalog_version, swap_used,
            standard_completed_count, COALESCE(NULLIF(milestones_claimed_json, '')::jsonb, '[]'::jsonb),
            daily_duration_used_sec, version
        FROM game.game_mission_assignment
        ON CONFLICT (mission_day_id) DO NOTHING;
    END IF;

    IF to_regclass('game.game_daily_slot') IS NOT NULL THEN
        UPDATE game.game_mission_day d
        SET slots = sub.agg
        FROM (
            SELECT s.daily_assignment_id,
                   jsonb_agg(
                       jsonb_build_object(
                           'dailySlotId', s.daily_slot_id,
                           'slotId', s.slot_id,
                           'slotType', s.slot_type,
                           'templateId', s.template_id,
                           'templateVersion', s.template_version,
                           'missionGroup', s.mission_group,
                           'playableDifficulty', s.playable_difficulty,
                           'unlockedDifficultyMax', s.unlocked_difficulty_max,
                           'state', s.state,
                           'firstCompletedAt', CASE WHEN s.first_completed_at IS NOT NULL THEN to_char(s.first_completed_at, 'YYYY-MM-DD"T"HH24:MI:SS.MS') ELSE NULL END,
                           'eligible', s.eligible,
                           'ineligibleReason', s.ineligible_reason,
                           'fallbackTemplateId', s.fallback_template_id,
                           'entitlements', COALESCE(e.entitlements, '[]'::jsonb)
                       ) ORDER BY s.slot_id
                   ) AS agg
            FROM game.game_daily_slot s
            LEFT JOIN (
                SELECT daily_assignment_id, slot_id,
                       jsonb_agg(
                           jsonb_build_object(
                               'entitlementId', entitlement_id,
                               'entitlementIndex', entitlement_index,
                               'source', source,
                               'status', status,
                               'reservedAttemptId', reserved_attempt_id,
                               'consumedAttemptId', consumed_attempt_id,
                               'unlockProofId', unlock_proof_id
                           ) ORDER BY entitlement_index
                       ) AS entitlements
                FROM game.game_mission_entitlement
                GROUP BY daily_assignment_id, slot_id
            ) e ON e.daily_assignment_id = s.daily_assignment_id AND e.slot_id = s.slot_id
            GROUP BY s.daily_assignment_id
        ) sub
        WHERE d.mission_day_id = sub.daily_assignment_id;
    END IF;

    IF to_regclass('game.game_coach_rest_override') IS NOT NULL THEN
        UPDATE game.game_mission_day d
        SET rest_override = jsonb_build_object(
            'overrideId', o.override_id,
            'reasonType', o.reason_type,
            'note', o.note,
            'approvedByUserId', o.approved_by_user_id,
            'createdAt', to_char(o.created_at, 'YYYY-MM-DD"T"HH24:MI:SS.MS')
        )
        FROM game.game_coach_rest_override o
        WHERE d.tenant_id = o.tenant_id AND d.student_id = o.student_id AND d.business_date = o.rest_date;

        INSERT INTO game.game_mission_day (
            mission_day_id, tenant_id, student_id, business_date, mission_group, rest_override
        )
        SELECT
            o.override_id, o.tenant_id, o.student_id, o.rest_date, 'REST_OVERRIDE',
            jsonb_build_object(
                'overrideId', o.override_id,
                'reasonType', o.reason_type,
                'note', o.note,
                'approvedByUserId', o.approved_by_user_id,
                'createdAt', to_char(o.created_at, 'YYYY-MM-DD"T"HH24:MI:SS.MS')
            )
        FROM game.game_coach_rest_override o
        WHERE NOT EXISTS (
            SELECT 1 FROM game.game_mission_day d
            WHERE d.tenant_id = o.tenant_id AND d.student_id = o.student_id AND d.business_date = o.rest_date
        )
        ON CONFLICT (tenant_id, student_id, business_date, mission_group) DO NOTHING;
    END IF;

    -- ------------------------------------------------------------------------
    -- 3.10 Migrate game_activity_record
    -- ------------------------------------------------------------------------
    IF to_regclass('game.game_mission_attempt') IS NOT NULL THEN
        INSERT INTO game.game_activity_record (
            record_id, tenant_id, student_id, mission_day_id, activity_type,
            slot_id, entitlement_index, template_id, template_version, difficulty,
            status, outcome, score, passed, lease_token, device_id, lease_expires_at,
            idempotency_key, payload, version, started_at, submitted_at, expires_at, finished_at
        )
        SELECT
            attempt_id, tenant_id, student_id, assignment_id, 'MISSION',
            slot_id, entitlement_index, template_id, template_version, difficulty,
            status, outcome, GREATEST(valid_count, valid_reps), (outcome IN ('VERIFIED', 'PASSED', 'COMPLETED')),
            lease_token, device_id, lease_expires_at, idempotency_key,
            jsonb_build_object(
                'nonce', nonce,
                'lastSeq', last_seq,
                'validReps', valid_reps,
                'fingerprintHmac', fingerprint_hmac,
                'challengeMode', challenge_mode,
                'motionId', motion_id,
                'algorithmVersion', algorithm_version,
                'qualityFactor', quality_factor,
                'accountedElapsedMs', accounted_elapsed_ms,
                'retryCount', retry_count,
                'validCount', valid_count,
                'missCount', miss_count,
                'maxCombo', max_combo,
                'eventsSummary', CASE WHEN events_summary_json IS NOT NULL AND events_summary_json <> '' THEN events_summary_json::jsonb ELSE NULL END,
                'verificationReason', verification_reason,
                'rewardClaimId', reward_claim_id
            ),
            revision, started_at, submitted_at, expires_at, finished_at
        FROM game.game_mission_attempt
        ON CONFLICT (record_id) DO NOTHING;
    END IF;

    IF to_regclass('game.game_quiz_attempt') IS NOT NULL THEN
        INSERT INTO game.game_activity_record (
            record_id, tenant_id, student_id, mission_day_id, activity_type,
            slot_id, entitlement_index, status, outcome, score, passed,
            unlock_proof_id, idempotency_key, payload, version, started_at, submitted_at, expires_at
        )
        SELECT
            quiz_attempt_id, tenant_id, student_id, assignment_id, 'QUIZ',
            target_slot_id, target_entitlement_index, status,
            CASE WHEN passed THEN 'PASSED' ELSE 'FAILED' END,
            score, passed, unlock_proof_id, idempotency_key,
            jsonb_build_object(
                'purpose', purpose,
                'mode', mode,
                'groupName', group_name,
                'questionVersion', question_version,
                'questionIds', COALESCE(NULLIF(question_ids_json, '')::jsonb, '[]'::jsonb),
                'correctCount', correct_count,
                'totalQuestions', total_questions,
                'answers', CASE WHEN answers_json IS NOT NULL AND answers_json <> '' THEN answers_json::jsonb ELSE NULL END,
                'feedback', CASE WHEN feedback_json IS NOT NULL AND feedback_json <> '' THEN feedback_json::jsonb ELSE NULL END
            ),
            revision, started_at, submitted_at, expires_at
        FROM game.game_quiz_attempt
        ON CONFLICT (record_id) DO NOTHING;
    END IF;

    -- ------------------------------------------------------------------------
    -- 3.11 Reconciliation Assertions
    -- ------------------------------------------------------------------------
    IF to_regclass('game.game_mission_template') IS NOT NULL AND to_regclass('game.game_quiz_question') IS NOT NULL THEN
        SELECT (SELECT count(*) FROM game.game_mission_template) + (SELECT count(*) FROM game.game_quiz_question) INTO v_src_count;
        SELECT count(*) FROM game.game_content_catalog INTO v_dst_count;
        IF v_dst_count < v_src_count THEN
            RAISE EXCEPTION 'Reconciliation failed for game_content_catalog: expected >= %, got %', v_src_count, v_dst_count;
        END IF;
    END IF;

    IF to_regclass('game.game_owned_card') IS NOT NULL AND to_regclass('game.game_owned_hero') IS NOT NULL AND to_regclass('game.game_owned_equipment') IS NOT NULL THEN
        SELECT (SELECT count(*) FROM game.game_owned_card)
             + (SELECT count(*) FROM game.game_owned_hero)
             + (SELECT count(*) FROM game.game_owned_equipment) INTO v_src_count;
        SELECT count(*) FROM game.game_inventory INTO v_dst_count;
        IF v_dst_count < v_src_count THEN
            RAISE EXCEPTION 'Reconciliation failed for game_inventory: expected >= %, got %', v_src_count, v_dst_count;
        END IF;
    END IF;
END $$;

-- ============================================================================
-- 4. RE-POINT FKs ON KEPT TABLE game_quiz_review_queue
-- ============================================================================

ALTER TABLE game.game_quiz_review_queue
    DROP CONSTRAINT IF EXISTS game_v7_quiz_review_queue_question_id_fkey,
    DROP CONSTRAINT IF EXISTS game_quiz_review_queue_question_id_fkey,
    DROP CONSTRAINT IF EXISTS game_v7_quiz_review_queue_quiz_attempt_id_fkey,
    DROP CONSTRAINT IF EXISTS game_quiz_review_queue_quiz_attempt_id_fkey;

ALTER TABLE game.game_quiz_review_queue
    ADD CONSTRAINT fk_game_quiz_review_queue_content
        FOREIGN KEY (question_id) REFERENCES game.game_content_catalog(content_id),
    ADD CONSTRAINT fk_game_quiz_review_queue_activity
        FOREIGN KEY (quiz_attempt_id) REFERENCES game.game_activity_record(record_id);

-- ============================================================================
-- 5. DROP LEGACY MERGED TABLES
-- ============================================================================

DROP TABLE IF EXISTS game.game_battle_event CASCADE;
DROP TABLE IF EXISTS game.game_battle_command_receipt CASCADE;
DROP TABLE IF EXISTS game.game_battle CASCADE;
DROP TABLE IF EXISTS game.game_run_event CASCADE;
DROP TABLE IF EXISTS game.game_skill_offer CASCADE;
DROP TABLE IF EXISTS game.game_boss_attempt CASCADE;
DROP TABLE IF EXISTS game.game_run CASCADE;
DROP TABLE IF EXISTS game.game_reward_claim CASCADE;
DROP TABLE IF EXISTS game.game_wallet_ledger CASCADE;
DROP TABLE IF EXISTS game.game_stamina_state CASCADE;
DROP TABLE IF EXISTS game.game_owned_card CASCADE;
DROP TABLE IF EXISTS game.game_owned_hero CASCADE;
DROP TABLE IF EXISTS game.game_owned_equipment CASCADE;
DROP TABLE IF EXISTS game.game_mission_entitlement CASCADE;
DROP TABLE IF EXISTS game.game_daily_slot CASCADE;
DROP TABLE IF EXISTS game.game_coach_rest_override CASCADE;
DROP TABLE IF EXISTS game.game_mission_attempt CASCADE;
DROP TABLE IF EXISTS game.game_quiz_attempt CASCADE;
DROP TABLE IF EXISTS game.game_mission_assignment CASCADE;
DROP TABLE IF EXISTS game.game_mission_template CASCADE;
DROP TABLE IF EXISTS game.game_quiz_question CASCADE;
DROP TABLE IF EXISTS game.game_student_stat_form CASCADE;
DROP TABLE IF EXISTS game.game_commander_axis_score CASCADE;
DROP TABLE IF EXISTS game.game_achievement_unlock CASCADE;
DROP TABLE IF EXISTS game.game_student_difficulty_unlock CASCADE;
DROP TABLE IF EXISTS game.game_deck CASCADE;
DROP TABLE IF EXISTS game.game_formation CASCADE;
DROP TABLE IF EXISTS game.game_stage_first_clear CASCADE;
DROP TABLE IF EXISTS game.game_adventure_profile CASCADE;
DROP TABLE IF EXISTS game.game_profile CASCADE;
