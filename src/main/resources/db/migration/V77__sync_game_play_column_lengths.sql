-- V77: Sync game_play_session & game_play_event VARCHAR column lengths back to V76 contract
-- (reverts Hibernate ddl-auto=update widening to varchar(255) after verifying no row exceeds target length).

DO $$
DECLARE
    v_count BIGINT;
BEGIN
    -- game.game_play_session length checks
    SELECT COUNT(*) INTO v_count FROM game.game_play_session WHERE char_length(session_type) > 24;
    IF v_count > 0 THEN
        RAISE EXCEPTION 'Cannot narrow game.game_play_session.session_type to VARCHAR(24): % rows exceed limit', v_count;
    END IF;

    SELECT COUNT(*) INTO v_count FROM game.game_play_session WHERE mode IS NOT NULL AND char_length(mode) > 32;
    IF v_count > 0 THEN
        RAISE EXCEPTION 'Cannot narrow game.game_play_session.mode to VARCHAR(32): % rows exceed limit', v_count;
    END IF;

    SELECT COUNT(*) INTO v_count FROM game.game_play_session WHERE catalog_version IS NOT NULL AND char_length(catalog_version) > 32;
    IF v_count > 0 THEN
        RAISE EXCEPTION 'Cannot narrow game.game_play_session.catalog_version to VARCHAR(32): % rows exceed limit', v_count;
    END IF;

    SELECT COUNT(*) INTO v_count FROM game.game_play_session WHERE char_length(status) > 32;
    IF v_count > 0 THEN
        RAISE EXCEPTION 'Cannot narrow game.game_play_session.status to VARCHAR(32): % rows exceed limit', v_count;
    END IF;

    SELECT COUNT(*) INTO v_count FROM game.game_play_session WHERE outcome IS NOT NULL AND char_length(outcome) > 32;
    IF v_count > 0 THEN
        RAISE EXCEPTION 'Cannot narrow game.game_play_session.outcome to VARCHAR(32): % rows exceed limit', v_count;
    END IF;

    SELECT COUNT(*) INTO v_count FROM game.game_play_session WHERE char_length(target_id) > 64;
    IF v_count > 0 THEN
        RAISE EXCEPTION 'Cannot narrow game.game_play_session.target_id to VARCHAR(64): % rows exceed limit', v_count;
    END IF;

    SELECT COUNT(*) INTO v_count FROM game.game_play_session WHERE difficulty IS NOT NULL AND char_length(difficulty) > 16;
    IF v_count > 0 THEN
        RAISE EXCEPTION 'Cannot narrow game.game_play_session.difficulty to VARCHAR(16): % rows exceed limit', v_count;
    END IF;

    -- game.game_play_event length checks
    SELECT COUNT(*) INTO v_count FROM game.game_play_event WHERE char_length(event_kind) > 24;
    IF v_count > 0 THEN
        RAISE EXCEPTION 'Cannot narrow game.game_play_event.event_kind to VARCHAR(24): % rows exceed limit', v_count;
    END IF;

    SELECT COUNT(*) INTO v_count FROM game.game_play_event WHERE char_length(event_type) > 64;
    IF v_count > 0 THEN
        RAISE EXCEPTION 'Cannot narrow game.game_play_event.event_type to VARCHAR(64): % rows exceed limit', v_count;
    END IF;
END $$;

ALTER TABLE game.game_play_session
    ALTER COLUMN session_type TYPE VARCHAR(24),
    ALTER COLUMN mode TYPE VARCHAR(32),
    ALTER COLUMN catalog_version TYPE VARCHAR(32),
    ALTER COLUMN status TYPE VARCHAR(32),
    ALTER COLUMN outcome TYPE VARCHAR(32),
    ALTER COLUMN target_id TYPE VARCHAR(64),
    ALTER COLUMN difficulty TYPE VARCHAR(16);

ALTER TABLE game.game_play_event
    ALTER COLUMN event_kind TYPE VARCHAR(24),
    ALTER COLUMN event_type TYPE VARCHAR(64);
