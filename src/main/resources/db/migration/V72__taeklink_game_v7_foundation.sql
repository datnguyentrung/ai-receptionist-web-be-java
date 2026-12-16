-- TaekLink Game V7 (Jump King x Archero x Roguelite x Taekwondo) Additive Foundation
-- Strictly additive: zero drops or mutations to V6 tables.

CREATE TABLE IF NOT EXISTS game.game_v7_profile (
    v7_profile_id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL REFERENCES core.tenant(tenant_id),
    student_id UUID NOT NULL,
    catalog_version VARCHAR(32) NOT NULL DEFAULT 'v7.1',
    unlocked_chapter_ids_json TEXT NOT NULL DEFAULT '["ch1_dojo"]',
    completed_chapter_ids_json TEXT NOT NULL DEFAULT '[]',
    owned_ultimate_ids_json TEXT NOT NULL DEFAULT '["cuon360"]',
    equipped_ultimate_id VARCHAR(64) NOT NULL DEFAULT 'cuon360',
    owned_skin_ids_json TEXT NOT NULL DEFAULT '["tbot_classic"]',
    active_skin_id VARCHAR(64) NOT NULL DEFAULT 'tbot_classic',
    tutorial_flags_json TEXT NOT NULL DEFAULT '{}',
    revision INT NOT NULL DEFAULT 1,
    created_at TIMESTAMP NOT NULL DEFAULT now(),
    updated_at TIMESTAMP NOT NULL DEFAULT now(),
    CONSTRAINT uk_game_v7_profile_tenant_student UNIQUE (tenant_id, student_id)
);

CREATE TABLE IF NOT EXISTS game.game_v7_run (
    run_id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL REFERENCES core.tenant(tenant_id),
    student_id UUID NOT NULL,
    chapter_id VARCHAR(64) NOT NULL,
    catalog_version VARCHAR(32) NOT NULL,
    status VARCHAR(32) NOT NULL DEFAULT 'CLIMBING',
    scene VARCHAR(32) NOT NULL DEFAULT 'CLIMBING',
    seed BIGINT NOT NULL,
    gate_unlocked BOOLEAN NOT NULL DEFAULT FALSE,
    last_safe_x DOUBLE PRECISION NOT NULL DEFAULT 180,
    last_safe_y DOUBLE PRECISION NOT NULL DEFAULT 0,
    best_height DOUBLE PRECISION NOT NULL DEFAULT 0,
    visited_platform_ids_json TEXT NOT NULL DEFAULT '[]',
    collected_seal_ids_json TEXT NOT NULL DEFAULT '[]',
    boss_loot_claimed_thresholds_json TEXT NOT NULL DEFAULT '[]',
    physical_snapshot_json TEXT NOT NULL DEFAULT '{}',
    combat_stats_json TEXT NOT NULL DEFAULT '{}',
    climbing_build_json TEXT NOT NULL DEFAULT '{}',
    active_build_json TEXT NOT NULL DEFAULT '{}',
    active_boss_attempt_id UUID NULL,
    revision INT NOT NULL DEFAULT 1,
    started_at TIMESTAMP NOT NULL DEFAULT now(),
    ended_at TIMESTAMP NULL,
    updated_at TIMESTAMP NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS idx_game_v7_run_tenant_student_status
    ON game.game_v7_run (tenant_id, student_id, status);

CREATE TABLE IF NOT EXISTS game.game_v7_skill_offer (
    offer_id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL REFERENCES core.tenant(tenant_id),
    run_id UUID NOT NULL REFERENCES game.game_v7_run(run_id),
    student_id UUID NOT NULL,
    source_type VARCHAR(32) NOT NULL,
    source_id VARCHAR(128) NOT NULL,
    seed BIGINT NOT NULL,
    choices_json TEXT NOT NULL,
    status VARCHAR(32) NOT NULL DEFAULT 'PENDING',
    selected_option_id VARCHAR(64) NULL,
    created_at TIMESTAMP NOT NULL DEFAULT now(),
    resolved_at TIMESTAMP NULL,
    CONSTRAINT uk_game_v7_offer_run_source UNIQUE (run_id, source_type, source_id)
);

CREATE INDEX IF NOT EXISTS idx_game_v7_offer_tenant_run
    ON game.game_v7_skill_offer (tenant_id, run_id);

CREATE TABLE IF NOT EXISTS game.game_v7_boss_attempt (
    attempt_id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL REFERENCES core.tenant(tenant_id),
    run_id UUID NOT NULL REFERENCES game.game_v7_run(run_id),
    student_id UUID NOT NULL,
    chapter_id VARCHAR(64) NOT NULL,
    equipped_ultimate_id VARCHAR(64) NOT NULL,
    status VARCHAR(32) NOT NULL DEFAULT 'IN_PROGRESS',
    outcome VARCHAR(32) NULL,
    clock_sec DOUBLE PRECISION NULL,
    damage_done DOUBLE PRECISION NULL,
    ultimate_casts_json TEXT NULL,
    boss_loot_thresholds_json TEXT NULL,
    verification_status VARCHAR(32) NOT NULL DEFAULT 'PENDING',
    verification_reason VARCHAR(256) NULL,
    reward_coins INT NOT NULL DEFAULT 0,
    reward_exp INT NOT NULL DEFAULT 0,
    started_at TIMESTAMP NOT NULL DEFAULT now(),
    finished_at TIMESTAMP NULL
);

CREATE INDEX IF NOT EXISTS idx_game_v7_boss_attempt_tenant_run
    ON game.game_v7_boss_attempt (tenant_id, run_id);

CREATE TABLE IF NOT EXISTS game.game_v7_run_event (
    event_id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL REFERENCES core.tenant(tenant_id),
    run_id UUID NOT NULL REFERENCES game.game_v7_run(run_id),
    student_id UUID NOT NULL,
    seq INT NOT NULL,
    event_type VARCHAR(64) NOT NULL,
    payload_json TEXT NOT NULL DEFAULT '{}',
    created_at TIMESTAMP NOT NULL DEFAULT now(),
    CONSTRAINT uk_game_v7_run_event_seq UNIQUE (run_id, seq)
);

CREATE INDEX IF NOT EXISTS idx_game_v7_run_event_tenant_run
    ON game.game_v7_run_event (tenant_id, run_id);

CREATE TABLE IF NOT EXISTS game.game_v7_reward_claim (
    claim_id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL REFERENCES core.tenant(tenant_id),
    student_id UUID NOT NULL,
    run_id UUID NULL REFERENCES game.game_v7_run(run_id),
    claim_key VARCHAR(160) NOT NULL,
    reward_type VARCHAR(64) NOT NULL,
    coins_amount INT NOT NULL DEFAULT 0,
    exp_amount INT NOT NULL DEFAULT 0,
    created_at TIMESTAMP NOT NULL DEFAULT now(),
    CONSTRAINT uk_game_v7_reward_claim_key UNIQUE (tenant_id, student_id, claim_key)
);

CREATE INDEX IF NOT EXISTS idx_game_v7_reward_claim_tenant_student
    ON game.game_v7_reward_claim (tenant_id, student_id);

-- Enable & force PostgreSQL Row-Level Security on all V7 tenant-scoped tables
DO $$
DECLARE
    tbl TEXT;
BEGIN
    FOREACH tbl IN ARRAY ARRAY[
        'game_v7_profile',
        'game_v7_run',
        'game_v7_skill_offer',
        'game_v7_boss_attempt',
        'game_v7_run_event',
        'game_v7_reward_claim'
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
