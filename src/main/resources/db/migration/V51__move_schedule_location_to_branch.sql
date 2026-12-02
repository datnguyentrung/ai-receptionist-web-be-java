-- Move schedule location from catalog.class_schedule to core.branch (branch_location).

ALTER TABLE core.branch
    ADD COLUMN IF NOT EXISTS branch_location VARCHAR(50) NOT NULL DEFAULT 'INDOOR';

ALTER TABLE catalog.class_schedule
    DROP COLUMN IF EXISTS location;
