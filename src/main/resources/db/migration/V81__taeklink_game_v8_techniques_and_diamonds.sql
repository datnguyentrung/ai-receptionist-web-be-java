-- TaekLink Game V8: Persistent Technique Card ownership & Diamond currency
-- Preserves all existing player progress, equipped loadouts, and wallet balances.

ALTER TABLE game.game_player
    ADD COLUMN IF NOT EXISTS owned_technique_ids jsonb NOT NULL DEFAULT '["tolo","bande"]'::jsonb;

-- Backfill owned_technique_ids preserving any previously equipped techniques plus starters
UPDATE game.game_player
SET owned_technique_ids = (
    SELECT jsonb_agg(DISTINCT val)
    FROM (
        SELECT 'tolo'::text AS val
        UNION ALL
        SELECT 'bande'::text AS val
        UNION ALL
        SELECT jsonb_array_elements_text(COALESCE(equipped_loadout, '[]'::jsonb)) AS val
    ) s
);

-- Ensure V8 players have at least 2 loadout slots unlocked (Chiêu 1 & Chiêu 2)
UPDATE game.game_player
SET unlocked_loadout_slots = 2
WHERE unlocked_loadout_slots < 2;

ALTER TABLE game.game_wallet
    ADD COLUMN IF NOT EXISTS diamonds integer NOT NULL DEFAULT 0 CHECK (diamonds >= 0);
