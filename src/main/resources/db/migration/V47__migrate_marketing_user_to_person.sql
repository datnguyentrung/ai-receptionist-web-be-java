-- V47: Migrate Marketing foreign keys from security.users(user_id) to core.person(person_id)

-- 1. marketing.marketing_team_member
ALTER TABLE marketing.marketing_team_member
    DROP CONSTRAINT IF EXISTS fk_mkt_member_membership,
    DROP CONSTRAINT IF EXISTS marketing_team_member_user_id_fkey;
DROP INDEX IF EXISTS marketing.idx_mkt_member_user_history;
DROP INDEX IF EXISTS marketing.uk_mkt_member_active;

ALTER TABLE marketing.marketing_team_member
    ADD COLUMN IF NOT EXISTS person_id UUID REFERENCES core.person(person_id);

UPDATE marketing.marketing_team_member m
SET person_id = up.person_id
FROM core.user_person up
WHERE m.user_id = up.user_id AND m.tenant_id = up.tenant_id AND m.person_id IS NULL;

ALTER TABLE marketing.marketing_team_member
    ALTER COLUMN person_id SET NOT NULL,
    DROP COLUMN user_id;

CREATE INDEX idx_mkt_member_person_history ON marketing.marketing_team_member (tenant_id, person_id, joined_at);
CREATE UNIQUE INDEX uk_mkt_member_active ON marketing.marketing_team_member (tenant_id, marketing_team_id, person_id) WHERE left_at IS NULL;

-- 2. marketing.marketing_content
ALTER TABLE marketing.marketing_content
    DROP CONSTRAINT IF EXISTS fk_mkt_content_primary_membership,
    DROP CONSTRAINT IF EXISTS marketing_content_primary_user_id_fkey;
DROP INDEX IF EXISTS marketing.idx_mkt_content_user_published;

ALTER TABLE marketing.marketing_content
    ADD COLUMN IF NOT EXISTS primary_person_id UUID REFERENCES core.person(person_id);

UPDATE marketing.marketing_content c
SET primary_person_id = up.person_id
FROM core.user_person up
WHERE c.primary_user_id = up.user_id AND c.tenant_id = up.tenant_id AND c.primary_person_id IS NULL;

ALTER TABLE marketing.marketing_content
    ALTER COLUMN primary_person_id SET NOT NULL,
    DROP COLUMN primary_user_id;

CREATE INDEX idx_mkt_content_person_published ON marketing.marketing_content (tenant_id, primary_person_id, published_at);

-- 3. marketing.marketing_content_contributor
ALTER TABLE marketing.marketing_content_contributor
    DROP CONSTRAINT IF EXISTS fk_mkt_contrib_membership,
    DROP CONSTRAINT IF EXISTS uk_mkt_contributor_content_user,
    DROP CONSTRAINT IF EXISTS marketing_content_contributor_user_id_fkey;
DROP INDEX IF EXISTS marketing.idx_mkt_contributor_user;

ALTER TABLE marketing.marketing_content_contributor
    ADD COLUMN IF NOT EXISTS person_id UUID REFERENCES core.person(person_id);

UPDATE marketing.marketing_content_contributor cc
SET person_id = up.person_id
FROM core.user_person up
WHERE cc.user_id = up.user_id AND cc.tenant_id = up.tenant_id AND cc.person_id IS NULL;

ALTER TABLE marketing.marketing_content_contributor
    ALTER COLUMN person_id SET NOT NULL,
    DROP COLUMN user_id,
    ADD CONSTRAINT uk_mkt_contributor_content_person UNIQUE (tenant_id, marketing_content_id, person_id);

CREATE INDEX idx_mkt_contributor_person ON marketing.marketing_content_contributor (tenant_id, person_id, marketing_content_id);

-- 4. marketing.marketing_referral_event
ALTER TABLE marketing.marketing_referral_event
    DROP CONSTRAINT IF EXISTS fk_mkt_ref_membership,
    DROP CONSTRAINT IF EXISTS marketing_referral_event_referrer_user_id_fkey;
DROP INDEX IF EXISTS marketing.idx_mkt_ref_user_event_time;

ALTER TABLE marketing.marketing_referral_event
    ADD COLUMN IF NOT EXISTS referrer_person_id UUID REFERENCES core.person(person_id);

UPDATE marketing.marketing_referral_event re
SET referrer_person_id = up.person_id
FROM core.user_person up
WHERE re.referrer_user_id = up.user_id AND re.tenant_id = up.tenant_id AND re.referrer_person_id IS NULL;

ALTER TABLE marketing.marketing_referral_event
    DROP COLUMN referrer_user_id;

CREATE INDEX idx_mkt_ref_person_event_time ON marketing.marketing_referral_event (tenant_id, referrer_person_id, event_type, occurred_at);

-- 5. marketing.marketing_target
ALTER TABLE marketing.marketing_target
    DROP CONSTRAINT IF EXISTS fk_mkt_target_membership,
    DROP CONSTRAINT IF EXISTS ck_marketing_target,
    DROP CONSTRAINT IF EXISTS marketing_target_user_id_fkey;
DROP INDEX IF EXISTS marketing.uk_mkt_target_user_period;

ALTER TABLE marketing.marketing_target
    ADD COLUMN IF NOT EXISTS person_id UUID REFERENCES core.person(person_id);

UPDATE marketing.marketing_target t
SET person_id = up.person_id
FROM core.user_person up
WHERE t.user_id = up.user_id AND t.tenant_id = up.tenant_id AND t.person_id IS NULL;

ALTER TABLE marketing.marketing_target
    DROP COLUMN user_id,
    ADD CONSTRAINT ck_marketing_target CHECK (
        (period_end > period_start) AND (target_value > 0) AND (
            (scope IN ('TENANT','USER_DEFAULT') AND marketing_team_id IS NULL AND person_id IS NULL)
            OR (scope = 'TEAM' AND marketing_team_id IS NOT NULL AND person_id IS NULL)
            OR (scope = 'USER' AND person_id IS NOT NULL AND marketing_team_id IS NULL)
        )
    );

CREATE UNIQUE INDEX uk_mkt_target_person_period ON marketing.marketing_target (tenant_id, person_id, target_type, period_type, period_start, period_end) WHERE scope = 'USER';

-- 6. crm.lead
ALTER TABLE crm.lead
    DROP CONSTRAINT IF EXISTS fk_crm_lead_mkt_ref_membership;
DROP INDEX IF EXISTS crm.idx_crm_lead_mkt_referrer_created;

ALTER TABLE crm.lead
    ADD COLUMN IF NOT EXISTS referred_by_person_id UUID REFERENCES core.person(person_id);

UPDATE crm.lead l
SET referred_by_person_id = up.person_id
FROM core.user_person up
WHERE l.referred_by_user_id = up.user_id AND l.tenant_id = up.tenant_id AND l.referred_by_person_id IS NULL;

ALTER TABLE crm.lead
    DROP COLUMN referred_by_user_id;

CREATE INDEX idx_crm_lead_mkt_referrer_created ON crm.lead (tenant_id, referred_by_person_id, created_at);
