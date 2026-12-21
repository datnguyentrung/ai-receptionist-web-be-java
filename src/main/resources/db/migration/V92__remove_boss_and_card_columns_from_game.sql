-- V92: The climbing tower no longer has bosses, technique cards, ultimates, loadouts or upgrade offers.
-- Drops the now-unused columns. IRREVERSIBLE: back up game.game_player and game.game_play_session first.
-- The application code in this release does not read or write any of these columns, and every one of
-- them has a DEFAULT, so the code and this migration can be deployed in either order.
--
-- Left in place on purpose:
--   * game.game_play_session.session_type CHECK still lists 'BOSS_ATTEMPT'/'BATTLE' (old rows may exist).
--   * game_player_stats and all mission / quiz / wallet / ledger / parent tables.

ALTER TABLE game.game_player
    DROP COLUMN IF EXISTS owned_ultimate_ids,
    DROP COLUMN IF EXISTS equipped_ultimate_id,
    DROP COLUMN IF EXISTS owned_technique_ids,
    DROP COLUMN IF EXISTS equipped_loadout,
    DROP COLUMN IF EXISTS unlocked_loadout_slots,
    DROP COLUMN IF EXISTS active_deck_id,
    DROP COLUMN IF EXISTS decks,
    DROP COLUMN IF EXISTS formation,
    DROP COLUMN IF EXISTS stage_clears,
    DROP COLUMN IF EXISTS highest_stage_cleared;

ALTER TABLE game.game_play_session
    DROP COLUMN IF EXISTS skill_offers;
