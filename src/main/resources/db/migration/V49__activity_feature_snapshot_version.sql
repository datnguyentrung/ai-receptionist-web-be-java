CREATE TABLE security.activity_feature_revision (
 scope VARCHAR(16) PRIMARY KEY CHECK (scope = 'GLOBAL'),
 version BIGINT NOT NULL DEFAULT 0 CHECK (version >= 0),
 updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);
INSERT INTO security.activity_feature_revision(scope) VALUES ('GLOBAL');
