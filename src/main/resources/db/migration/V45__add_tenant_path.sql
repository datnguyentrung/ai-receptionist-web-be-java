-- =============================================================================
-- V45: Add core.tenant.path for tenant-prefixed routing
-- =============================================================================

ALTER TABLE core.tenant
    ADD COLUMN IF NOT EXISTS path VARCHAR(100);

WITH normalized AS (
    SELECT
        tenant_id,
        COALESCE(
            NULLIF(
                TRIM(BOTH '-' FROM REGEXP_REPLACE(LOWER(code), '[^a-z0-9]+', '-', 'g')),
                ''
            ),
            'tenant-' || LEFT(REPLACE(tenant_id::text, '-', ''), 8)
        ) AS base_slug
    FROM core.tenant
),
ranked AS (
    SELECT
        tenant_id,
        base_slug,
        ROW_NUMBER() OVER (PARTITION BY base_slug ORDER BY tenant_id) AS rn
    FROM normalized
)
UPDATE core.tenant t
SET path = CASE
    WHEN r.rn = 1 THEN LEFT(r.base_slug, 100)
    ELSE LEFT(r.base_slug, 91) || '-' || LEFT(REPLACE(t.tenant_id::text, '-', ''), 8)
END
FROM ranked r
WHERE t.tenant_id = r.tenant_id
  AND (t.path IS NULL OR BTRIM(t.path) = '');

ALTER TABLE core.tenant
    ALTER COLUMN path SET NOT NULL;

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1
        FROM pg_constraint
        WHERE conname = 'uk_tenant_path'
          AND conrelid = 'core.tenant'::regclass
    ) THEN
        ALTER TABLE core.tenant
            ADD CONSTRAINT uk_tenant_path UNIQUE (path);
    END IF;

    IF NOT EXISTS (
        SELECT 1
        FROM pg_constraint
        WHERE conname = 'chk_tenant_path_format'
          AND conrelid = 'core.tenant'::regclass
    ) THEN
        ALTER TABLE core.tenant
            ADD CONSTRAINT chk_tenant_path_format
            CHECK (path ~ '^[a-z0-9]+(?:-[a-z0-9]+)*$');
    END IF;
END $$;
