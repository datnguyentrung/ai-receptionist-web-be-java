-- Rename game_v7_* tables and v7_profile_id column to remove version-doc naming from schema

ALTER TABLE IF EXISTS game.game_v7_profile RENAME TO game_adventure_profile;
ALTER TABLE IF EXISTS game.game_adventure_profile RENAME COLUMN v7_profile_id TO adventure_profile_id;

ALTER TABLE IF EXISTS game.game_v7_run RENAME TO game_run;
ALTER TABLE IF EXISTS game.game_v7_skill_offer RENAME TO game_skill_offer;
ALTER TABLE IF EXISTS game.game_v7_boss_attempt RENAME TO game_boss_attempt;
ALTER TABLE IF EXISTS game.game_v7_run_event RENAME TO game_run_event;
ALTER TABLE IF EXISTS game.game_v7_reward_claim RENAME TO game_reward_claim;
ALTER TABLE IF EXISTS game.game_v7_mission_template RENAME TO game_mission_template;
ALTER TABLE IF EXISTS game.game_v7_daily_slot RENAME TO game_daily_slot;
ALTER TABLE IF EXISTS game.game_v7_mission_entitlement RENAME TO game_mission_entitlement;
ALTER TABLE IF EXISTS game.game_v7_quiz_question RENAME TO game_quiz_question;
ALTER TABLE IF EXISTS game.game_v7_quiz_review_queue RENAME TO game_quiz_review_queue;
ALTER TABLE IF EXISTS game.game_v7_student_stat_form RENAME TO game_student_stat_form;
ALTER TABLE IF EXISTS game.game_v7_coach_rest_override RENAME TO game_coach_rest_override;
ALTER TABLE IF EXISTS game.game_v7_student_difficulty_unlock RENAME TO game_student_difficulty_unlock;
