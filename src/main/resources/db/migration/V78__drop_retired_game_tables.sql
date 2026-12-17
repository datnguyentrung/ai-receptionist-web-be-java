-- The V7 runtime stores player, run, reward and mission state in the retained tables.
-- RESTRICT makes unexpected database dependencies fail the migration visibly.
DROP TABLE IF EXISTS
    game.game_inventory,
    game.game_inventory_item,
    game.game_inbox_item,
    game.game_boss_reward,
    game.game_boss_event,
    game.game_tower_progress,
    game.game_weekly_progress,
    game.game_assessment_protocol,
    game.game_catalog_version,
    game.game_admin_audit_log
RESTRICT;
