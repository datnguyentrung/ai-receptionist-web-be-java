-- V71: TaekLink Game Foundation (GDD V6.0)
-- Tenant-scoped, immutable ledger, authoritative combat state, RLS enabled.

CREATE SCHEMA IF NOT EXISTS game;

CREATE TABLE IF NOT EXISTS game.game_profile (
    game_profile_id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL REFERENCES core.tenant(tenant_id),
    student_id UUID NOT NULL,
    visual_id VARCHAR(16) NOT NULL DEFAULT 'P01',
    account_xp INTEGER NOT NULL DEFAULT 0 CHECK (account_xp >= 0),
    account_level INTEGER NOT NULL DEFAULT 1 CHECK (account_level BETWEEN 1 AND 50),
    highest_stage_cleared INTEGER NOT NULL DEFAULT 0 CHECK (highest_stage_cleared >= 0),
    active_deck_id UUID NULL,
    active_title VARCHAR(80) NULL,
    active_frame_id VARCHAR(32) NULL,
    leaderboard_opt_in BOOLEAN NOT NULL DEFAULT false,
    tutorial_completed BOOLEAN NOT NULL DEFAULT false,
    active_catalog_version VARCHAR(32) NOT NULL DEFAULT '6.0.0',
    version INTEGER NOT NULL DEFAULT 0,
    created_at TIMESTAMP NOT NULL DEFAULT now(),
    updated_at TIMESTAMP NOT NULL DEFAULT now(),
    CONSTRAINT uk_game_profile_tenant_student UNIQUE (tenant_id, student_id)
);

CREATE TABLE IF NOT EXISTS game.game_parent_policy (
    parent_policy_id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL REFERENCES core.tenant(tenant_id),
    student_id UUID NOT NULL,
    game_enabled BOOLEAN NOT NULL DEFAULT true,
    camera_consent_granted BOOLEAN NOT NULL DEFAULT false,
    camera_consent_version INTEGER NOT NULL DEFAULT 0,
    camera_profile VARCHAR(16) NOT NULL DEFAULT 'P0',
    leaderboard_allowed BOOLEAN NOT NULL DEFAULT false,
    daily_gameplay_limit_sec INTEGER NOT NULL DEFAULT 1200 CHECK (daily_gameplay_limit_sec BETWEEN 0 AND 1200),
    daily_screen_limit_sec INTEGER NOT NULL DEFAULT 1800 CHECK (daily_screen_limit_sec BETWEEN 0 AND 1800),
    quiet_hours_start VARCHAR(5) NULL,
    quiet_hours_end VARCHAR(5) NULL,
    updated_by_user_id UUID NULL,
    version INTEGER NOT NULL DEFAULT 0,
    created_at TIMESTAMP NOT NULL DEFAULT now(),
    updated_at TIMESTAMP NOT NULL DEFAULT now(),
    CONSTRAINT uk_game_parent_policy UNIQUE (tenant_id, student_id)
);

CREATE TABLE IF NOT EXISTS game.game_gameplay_lease (
    lease_id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL REFERENCES core.tenant(tenant_id),
    student_id UUID NOT NULL,
    local_date DATE NOT NULL,
    active_session_token VARCHAR(128) NULL,
    gameplay_used_sec INTEGER NOT NULL DEFAULT 0 CHECK (gameplay_used_sec >= 0),
    screen_used_sec INTEGER NOT NULL DEFAULT 0 CHECK (screen_used_sec >= 0),
    last_heartbeat_at TIMESTAMP NULL,
    version INTEGER NOT NULL DEFAULT 0,
    CONSTRAINT uk_game_lease_day UNIQUE (tenant_id, student_id, local_date)
);

CREATE TABLE IF NOT EXISTS game.game_wallet (
    wallet_id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL REFERENCES core.tenant(tenant_id),
    student_id UUID NOT NULL,
    gold_g INTEGER NOT NULL DEFAULT 500 CHECK (gold_g >= 0),
    attendance_j INTEGER NOT NULL DEFAULT 0 CHECK (attendance_j >= 0),
    card_fragments INTEGER NOT NULL DEFAULT 0 CHECK (card_fragments >= 0 AND card_fragments <= 999),
    debt_g INTEGER NOT NULL DEFAULT 0 CHECK (debt_g >= 0),
    debt_j INTEGER NOT NULL DEFAULT 0 CHECK (debt_j >= 0),
    version INTEGER NOT NULL DEFAULT 0,
    updated_at TIMESTAMP NOT NULL DEFAULT now(),
    CONSTRAINT uk_game_wallet UNIQUE (tenant_id, student_id)
);

CREATE TABLE IF NOT EXISTS game.game_wallet_ledger (
    ledger_id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL REFERENCES core.tenant(tenant_id),
    student_id UUID NOT NULL,
    currency VARCHAR(16) NOT NULL,
    delta_amount INTEGER NOT NULL,
    balance_after INTEGER NOT NULL CHECK (balance_after >= 0),
    reason VARCHAR(64) NOT NULL,
    ref_id VARCHAR(128) NOT NULL,
    metadata_json TEXT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT now(),
    CONSTRAINT uk_game_ledger_idempotent UNIQUE (tenant_id, student_id, currency, reason, ref_id)
);

CREATE TABLE IF NOT EXISTS game.game_stamina_state (
    stamina_id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL REFERENCES core.tenant(tenant_id),
    student_id UUID NOT NULL,
    saved_stamina INTEGER NOT NULL DEFAULT 100 CHECK (saved_stamina BETWEEN 0 AND 100),
    anchor_epoch_sec BIGINT NOT NULL,
    daily_potion_date DATE NULL,
    daily_potion_count INTEGER NOT NULL DEFAULT 0 CHECK (daily_potion_count BETWEEN 0 AND 2),
    version INTEGER NOT NULL DEFAULT 0,
    CONSTRAINT uk_game_stamina UNIQUE (tenant_id, student_id)
);

CREATE TABLE IF NOT EXISTS game.game_assessment_protocol (
    protocol_id VARCHAR(32) PRIMARY KEY,
    tenant_id UUID NOT NULL REFERENCES core.tenant(tenant_id),
    axis VARCHAR(16) NOT NULL,
    unit VARCHAR(32) NOT NULL,
    profile_id VARCHAR(16) NOT NULL,
    low_value DOUBLE PRECISION NOT NULL,
    target_value DOUBLE PRECISION NOT NULL,
    higher_is_better BOOLEAN NOT NULL DEFAULT true,
    protocol_version INTEGER NOT NULL DEFAULT 1,
    status VARCHAR(24) NOT NULL DEFAULT 'DISABLED',
    approved_by_user_id UUID NULL,
    created_at TIMESTAMP NOT NULL DEFAULT now(),
    CHECK (target_value > low_value)
);

CREATE TABLE IF NOT EXISTS game.game_assessment_evidence (
    evidence_id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL REFERENCES core.tenant(tenant_id),
    student_id UUID NOT NULL,
    protocol_id VARCHAR(32) NOT NULL,
    protocol_version INTEGER NOT NULL,
    axis VARCHAR(16) NOT NULL,
    source_type VARCHAR(8) NOT NULL CHECK (source_type IN ('A', 'B')),
    raw_value DOUBLE PRECISION NOT NULL,
    normalized_score INTEGER NOT NULL CHECK (normalized_score BETWEEN 0 AND 100),
    status VARCHAR(24) NOT NULL DEFAULT 'CONFIRMED',
    session_ref VARCHAR(128) NULL,
    recorded_by_user_id UUID NULL,
    measured_at TIMESTAMP NOT NULL DEFAULT now(),
    CONSTRAINT uk_game_evidence_ref UNIQUE (tenant_id, student_id, protocol_id, session_ref)
);

CREATE TABLE IF NOT EXISTS game.game_commander_axis_score (
    axis_score_id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL REFERENCES core.tenant(tenant_id),
    student_id UUID NOT NULL,
    axis VARCHAR(16) NOT NULL,
    confirmed_score_b INTEGER NULL CHECK (confirmed_score_b IS NULL OR (confirmed_score_b BETWEEN 0 AND 100)),
    provisional_score_a INTEGER NULL CHECK (provisional_score_a IS NULL OR (provisional_score_a BETWEEN 0 AND 100)),
    protocol_version INTEGER NOT NULL DEFAULT 1,
    last_measured_at TIMESTAMP NULL,
    review_required BOOLEAN NOT NULL DEFAULT false,
    version INTEGER NOT NULL DEFAULT 0,
    CONSTRAINT uk_game_axis_score UNIQUE (tenant_id, student_id, axis)
);

CREATE TABLE IF NOT EXISTS game.game_mission_assignment (
    assignment_id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL REFERENCES core.tenant(tenant_id),
    student_id UUID NOT NULL,
    local_date DATE NOT NULL,
    mission_group VARCHAR(24) NOT NULL,
    template_id VARCHAR(32) NOT NULL,
    params_json TEXT NOT NULL,
    status VARCHAR(24) NOT NULL DEFAULT 'AVAILABLE',
    quiz_attempts_used INTEGER NOT NULL DEFAULT 0,
    move_attempts_used INTEGER NOT NULL DEFAULT 0,
    catalog_version VARCHAR(32) NOT NULL,
    version INTEGER NOT NULL DEFAULT 0,
    CONSTRAINT uk_game_mission_day_group UNIQUE (tenant_id, student_id, local_date, mission_group)
);

CREATE TABLE IF NOT EXISTS game.game_mission_attempt (
    attempt_id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL REFERENCES core.tenant(tenant_id),
    student_id UUID NOT NULL,
    assignment_id UUID NOT NULL REFERENCES game.game_mission_assignment(assignment_id),
    nonce VARCHAR(64) NOT NULL,
    last_seq INTEGER NOT NULL DEFAULT 0,
    valid_reps INTEGER NOT NULL DEFAULT 0,
    outcome VARCHAR(24) NOT NULL DEFAULT 'IN_PROGRESS',
    fingerprint_hmac VARCHAR(128) NULL,
    expires_at TIMESTAMP NOT NULL,
    finished_at TIMESTAMP NULL
);

CREATE TABLE IF NOT EXISTS game.game_quiz_attempt (
    quiz_attempt_id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL REFERENCES core.tenant(tenant_id),
    student_id UUID NOT NULL,
    assignment_id UUID NOT NULL REFERENCES game.game_mission_assignment(assignment_id),
    question_ids_json TEXT NOT NULL,
    correct_count INTEGER NOT NULL DEFAULT 0,
    passed BOOLEAN NOT NULL DEFAULT false,
    submitted_at TIMESTAMP NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS game.game_attendance_entitlement (
    entitlement_id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL REFERENCES core.tenant(tenant_id),
    student_id UUID NOT NULL,
    original_session_id UUID NOT NULL,
    week_key VARCHAR(16) NOT NULL,
    reward_j INTEGER NOT NULL DEFAULT 0,
    reward_g INTEGER NOT NULL DEFAULT 0,
    status VARCHAR(24) NOT NULL DEFAULT 'GRANTED',
    created_at TIMESTAMP NOT NULL DEFAULT now(),
    CONSTRAINT uk_game_attendance_entitlement UNIQUE (tenant_id, student_id, original_session_id)
);

CREATE TABLE IF NOT EXISTS game.game_owned_hero (
    owned_hero_id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL REFERENCES core.tenant(tenant_id),
    student_id UUID NOT NULL,
    hero_id VARCHAR(16) NOT NULL,
    level INTEGER NOT NULL DEFAULT 1 CHECK (level BETWEEN 1 AND 20),
    unlocked_at TIMESTAMP NOT NULL DEFAULT now(),
    CONSTRAINT uk_game_owned_hero UNIQUE (tenant_id, student_id, hero_id)
);

CREATE TABLE IF NOT EXISTS game.game_owned_card (
    owned_card_id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL REFERENCES core.tenant(tenant_id),
    student_id UUID NOT NULL,
    card_id VARCHAR(16) NOT NULL,
    level INTEGER NOT NULL DEFAULT 1 CHECK (level BETWEEN 1 AND 5),
    unlocked_at TIMESTAMP NOT NULL DEFAULT now(),
    CONSTRAINT uk_game_owned_card UNIQUE (tenant_id, student_id, card_id)
);

CREATE TABLE IF NOT EXISTS game.game_owned_equipment (
    owned_equipment_id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL REFERENCES core.tenant(tenant_id),
    student_id UUID NOT NULL,
    equipment_id VARCHAR(16) NOT NULL,
    rarity_rank INTEGER NOT NULL DEFAULT 1 CHECK (rarity_rank BETWEEN 1 AND 7),
    level INTEGER NOT NULL DEFAULT 1 CHECK (level BETWEEN 1 AND 10),
    equipped_slot VARCHAR(16) NULL,
    unlocked_at TIMESTAMP NOT NULL DEFAULT now(),
    CONSTRAINT uk_game_owned_equipment UNIQUE (tenant_id, student_id, equipment_id)
);

CREATE TABLE IF NOT EXISTS game.game_inventory_item (
    inventory_item_id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL REFERENCES core.tenant(tenant_id),
    student_id UUID NOT NULL,
    item_id VARCHAR(32) NOT NULL,
    quantity INTEGER NOT NULL DEFAULT 0 CHECK (quantity >= 0 AND quantity <= 999),
    CONSTRAINT uk_game_inventory_item UNIQUE (tenant_id, student_id, item_id)
);

CREATE TABLE IF NOT EXISTS game.game_inbox_item (
    inbox_item_id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL REFERENCES core.tenant(tenant_id),
    student_id UUID NOT NULL,
    item_id VARCHAR(32) NOT NULL,
    quantity INTEGER NOT NULL CHECK (quantity > 0),
    claimed BOOLEAN NOT NULL DEFAULT false,
    expires_at TIMESTAMP NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS game.game_deck (
    deck_id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL REFERENCES core.tenant(tenant_id),
    student_id UUID NOT NULL,
    preset_index INTEGER NOT NULL CHECK (preset_index BETWEEN 1 AND 3),
    name VARCHAR(64) NOT NULL,
    card_ids_json TEXT NOT NULL,
    updated_at TIMESTAMP NOT NULL DEFAULT now(),
    CONSTRAINT uk_game_deck_preset UNIQUE (tenant_id, student_id, preset_index)
);

CREATE TABLE IF NOT EXISTS game.game_formation (
    formation_id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL REFERENCES core.tenant(tenant_id),
    student_id UUID NOT NULL,
    slots_json TEXT NOT NULL,
    updated_at TIMESTAMP NOT NULL DEFAULT now(),
    CONSTRAINT uk_game_formation UNIQUE (tenant_id, student_id)
);

CREATE TABLE IF NOT EXISTS game.game_battle (
    battle_id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL REFERENCES core.tenant(tenant_id),
    student_id UUID NOT NULL,
    mode VARCHAR(24) NOT NULL,
    target_id VARCHAR(32) NOT NULL,
    difficulty VARCHAR(16) NOT NULL DEFAULT 'STANDARD',
    status VARCHAR(24) NOT NULL,
    current_round INTEGER NOT NULL DEFAULT 1,
    state_version INTEGER NOT NULL DEFAULT 1,
    last_seq INTEGER NOT NULL DEFAULT 0,
    rng_seed_enc VARCHAR(256) NOT NULL,
    rng_cursor BIGINT NOT NULL DEFAULT 0,
    catalog_version VARCHAR(32) NOT NULL,
    snapshot_json TEXT NOT NULL,
    writer_lease_id VARCHAR(128) NULL,
    st_spent INTEGER NOT NULL DEFAULT 0,
    reward_status VARCHAR(24) NOT NULL DEFAULT 'NONE',
    created_at TIMESTAMP NOT NULL DEFAULT now(),
    updated_at TIMESTAMP NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS game.game_battle_event (
    battle_event_id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL REFERENCES core.tenant(tenant_id),
    battle_id UUID NOT NULL REFERENCES game.game_battle(battle_id),
    seq INTEGER NOT NULL,
    state_version INTEGER NOT NULL,
    round_number INTEGER NOT NULL,
    event_type VARCHAR(40) NOT NULL,
    payload_json TEXT NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT now(),
    CONSTRAINT uk_game_battle_event_seq UNIQUE (battle_id, seq)
);

CREATE TABLE IF NOT EXISTS game.game_battle_command_receipt (
    receipt_id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL REFERENCES core.tenant(tenant_id),
    battle_id UUID NOT NULL REFERENCES game.game_battle(battle_id),
    action_id UUID NOT NULL,
    command_type VARCHAR(32) NOT NULL,
    accepted_version INTEGER NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT now(),
    CONSTRAINT uk_game_battle_action UNIQUE (battle_id, action_id)
);

CREATE TABLE IF NOT EXISTS game.game_stage_first_clear (
    first_clear_id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL REFERENCES core.tenant(tenant_id),
    student_id UUID NOT NULL,
    stage_number INTEGER NOT NULL,
    best_standard_stars INTEGER NOT NULL DEFAULT 0 CHECK (best_standard_stars BETWEEN 0 AND 3),
    cleared_at TIMESTAMP NOT NULL DEFAULT now(),
    CONSTRAINT uk_game_stage_first_clear UNIQUE (tenant_id, student_id, stage_number)
);

CREATE TABLE IF NOT EXISTS game.game_boss_event (
    boss_event_id VARCHAR(32) PRIMARY KEY,
    tenant_id UUID NOT NULL REFERENCES core.tenant(tenant_id),
    boss_id VARCHAR(16) NOT NULL,
    month_key VARCHAR(7) NOT NULL,
    starts_at TIMESTAMP NOT NULL,
    ends_at TIMESTAMP NOT NULL,
    status VARCHAR(24) NOT NULL DEFAULT 'ACTIVE'
);

CREATE TABLE IF NOT EXISTS game.game_boss_reward (
    boss_reward_id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL REFERENCES core.tenant(tenant_id),
    student_id UUID NOT NULL,
    boss_event_id VARCHAR(32) NOT NULL,
    difficulty VARCHAR(16) NOT NULL,
    granted_at TIMESTAMP NOT NULL DEFAULT now(),
    CONSTRAINT uk_game_boss_reward UNIQUE (tenant_id, student_id, boss_event_id, difficulty)
);

CREATE TABLE IF NOT EXISTS game.game_achievement_unlock (
    unlock_id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL REFERENCES core.tenant(tenant_id),
    student_id UUID NOT NULL,
    achievement_id VARCHAR(16) NOT NULL,
    catalog_version VARCHAR(32) NOT NULL DEFAULT '6.0.0',
    unlocked_at TIMESTAMP NOT NULL DEFAULT now(),
    CONSTRAINT uk_game_achievement UNIQUE (tenant_id, student_id, achievement_id)
);

CREATE TABLE IF NOT EXISTS game.game_tower_progress (
    tower_id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL REFERENCES core.tenant(tenant_id),
    student_id UUID NOT NULL,
    month_key VARCHAR(7) NOT NULL,
    highest_floor INTEGER NOT NULL DEFAULT 0 CHECK (highest_floor BETWEEN 0 AND 10),
    CONSTRAINT uk_game_tower_month UNIQUE (tenant_id, student_id, month_key)
);

CREATE TABLE IF NOT EXISTS game.game_weekly_progress (
    weekly_id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL REFERENCES core.tenant(tenant_id),
    student_id UUID NOT NULL,
    week_key VARCHAR(16) NOT NULL,
    days_40pt_count INTEGER NOT NULL DEFAULT 0,
    challenge_cleared BOOLEAN NOT NULL DEFAULT false,
    CONSTRAINT uk_game_weekly UNIQUE (tenant_id, student_id, week_key)
);

CREATE TABLE IF NOT EXISTS game.game_catalog_version (
    catalog_version_id VARCHAR(32) PRIMARY KEY,
    content_hash VARCHAR(128) NOT NULL,
    status VARCHAR(24) NOT NULL DEFAULT 'PUBLISHED',
    published_by_user_id UUID NULL,
    published_at TIMESTAMP NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS game.game_admin_audit_log (
    audit_id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL REFERENCES core.tenant(tenant_id),
    actor_user_id UUID NOT NULL,
    action VARCHAR(64) NOT NULL,
    target_ref VARCHAR(128) NOT NULL,
    old_value TEXT NULL,
    new_value TEXT NULL,
    reason VARCHAR(256) NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT now()
);

-- Enable RLS on all tenant-scoped tables
DO $$
DECLARE
    tbl TEXT;
BEGIN
    FOREACH tbl IN ARRAY ARRAY[
        'game_profile','game_parent_policy','game_gameplay_lease','game_wallet','game_wallet_ledger',
        'game_stamina_state','game_assessment_protocol','game_assessment_evidence','game_commander_axis_score',
        'game_mission_assignment','game_mission_attempt','game_quiz_attempt','game_attendance_entitlement',
        'game_owned_hero','game_owned_card','game_owned_equipment','game_inventory_item','game_inbox_item',
        'game_deck','game_formation','game_battle','game_battle_event','game_battle_command_receipt',
        'game_stage_first_clear','game_boss_event','game_boss_reward','game_achievement_unlock',
        'game_tower_progress','game_weekly_progress','game_admin_audit_log'
    ]
    LOOP
        EXECUTE format('ALTER TABLE game.%I ENABLE ROW LEVEL SECURITY', tbl);
        EXECUTE format('ALTER TABLE game.%I FORCE ROW LEVEL SECURITY', tbl);
        EXECUTE format('DROP POLICY IF EXISTS tenant_isolation_policy ON game.%I', tbl);
        EXECUTE format('CREATE POLICY tenant_isolation_policy ON game.%I USING (tenant_id = security.current_tenant_id()) WITH CHECK (tenant_id = security.current_tenant_id())', tbl);
    END LOOP;
END $$;
