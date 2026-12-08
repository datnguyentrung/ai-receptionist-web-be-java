-- Preserve the selected account as well as its selected profile. V47 removed
-- account columns; never guess an account when a profile has several owners.
ALTER TABLE marketing.marketing_content ADD COLUMN IF NOT EXISTS primary_user_id UUID REFERENCES security.users(user_id);
ALTER TABLE marketing.marketing_content_contributor ADD COLUMN IF NOT EXISTS user_id UUID REFERENCES security.users(user_id);
ALTER TABLE marketing.marketing_team_member ADD COLUMN IF NOT EXISTS user_id UUID REFERENCES security.users(user_id);

WITH links AS (
 SELECT tenant_id,person_id,(array_agg(DISTINCT user_id))[1] user_id
 FROM core.user_person WHERE active GROUP BY tenant_id,person_id HAVING count(DISTINCT user_id)=1
)
UPDATE marketing.marketing_content c SET primary_user_id=l.user_id FROM links l
WHERE c.tenant_id=l.tenant_id AND c.primary_person_id=l.person_id AND c.primary_user_id IS NULL;
WITH links AS (
 SELECT tenant_id,person_id,(array_agg(DISTINCT user_id))[1] user_id
 FROM core.user_person WHERE active GROUP BY tenant_id,person_id HAVING count(DISTINCT user_id)=1
)
UPDATE marketing.marketing_content_contributor c SET user_id=l.user_id FROM links l
WHERE c.tenant_id=l.tenant_id AND c.person_id=l.person_id AND c.user_id IS NULL;
WITH links AS (
 SELECT tenant_id,person_id,(array_agg(DISTINCT user_id))[1] user_id
 FROM core.user_person WHERE active GROUP BY tenant_id,person_id HAVING count(DISTINCT user_id)=1
)
UPDATE marketing.marketing_team_member c SET user_id=l.user_id FROM links l
WHERE c.tenant_id=l.tenant_id AND c.person_id=l.person_id AND c.user_id IS NULL;

DO $$ BEGIN
 IF EXISTS(SELECT 1 FROM marketing.marketing_content WHERE primary_user_id IS NULL)
 OR EXISTS(SELECT 1 FROM marketing.marketing_content_contributor WHERE user_id IS NULL)
 OR EXISTS(SELECT 1 FROM marketing.marketing_team_member WHERE user_id IS NULL) THEN
  RAISE EXCEPTION 'Marketing account backfill is ambiguous or missing: restore the original user IDs before applying V66';
 END IF;
END $$;
ALTER TABLE marketing.marketing_content ALTER COLUMN primary_user_id SET NOT NULL;
ALTER TABLE marketing.marketing_content_contributor ALTER COLUMN user_id SET NOT NULL;
ALTER TABLE marketing.marketing_team_member ALTER COLUMN user_id SET NOT NULL;
CREATE INDEX IF NOT EXISTS idx_mkt_content_user_published ON marketing.marketing_content(tenant_id,primary_user_id,published_at);
CREATE INDEX IF NOT EXISTS idx_mkt_contributor_user ON marketing.marketing_content_contributor(tenant_id,user_id,marketing_content_id);
