CREATE TABLE security.activity_feature_flag (
    feature_id VARCHAR(100) PRIMARY KEY,
    enabled BOOLEAN NOT NULL,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);
