-- ============================================================================
-- V80: Add multi-technique combat loadout & slot progression to game_player
-- ============================================================================

ALTER TABLE game.game_player
    ADD COLUMN IF NOT EXISTS equipped_loadout jsonb NOT NULL DEFAULT '["tolo"]'::jsonb;

ALTER TABLE game.game_player
    ADD COLUMN IF NOT EXISTS unlocked_loadout_slots integer NOT NULL DEFAULT 1;

-- Backfill unlocked_loadout_slots for existing players based on progression
UPDATE game.game_player
SET unlocked_loadout_slots = CASE
    WHEN jsonb_array_length(COALESCE(completed_chapter_ids, '[]'::jsonb)) > 0 THEN 3
    WHEN COALESCE(tutorial_flags->>'bossPracticeDone', 'false') = 'true' THEN 2
    ELSE 1
END
WHERE unlocked_loadout_slots < CASE
    WHEN jsonb_array_length(COALESCE(completed_chapter_ids, '[]'::jsonb)) > 0 THEN 3
    WHEN COALESCE(tutorial_flags->>'bossPracticeDone', 'false') = 'true' THEN 2
    ELSE 1
END;
