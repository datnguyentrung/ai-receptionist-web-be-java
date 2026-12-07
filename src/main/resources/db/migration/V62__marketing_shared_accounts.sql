-- Expand first; V63 migrates credentials before V64 removes legacy columns.
ALTER TABLE marketing.marketing_social_account ADD COLUMN access_token_encrypted TEXT;
ALTER TABLE marketing.marketing_social_account ADD CONSTRAINT uk_mkt_account_tenant_id UNIQUE (tenant_id,marketing_social_account_id);
CREATE TABLE marketing.marketing_social_account_team (
 tenant_id UUID NOT NULL,
 marketing_social_account_id UUID NOT NULL,
 marketing_team_id UUID NOT NULL,
 PRIMARY KEY (tenant_id,marketing_social_account_id,marketing_team_id),
 FOREIGN KEY (tenant_id,marketing_social_account_id) REFERENCES marketing.marketing_social_account(tenant_id,marketing_social_account_id),
 FOREIGN KEY (tenant_id,marketing_team_id) REFERENCES marketing.marketing_team(tenant_id,marketing_team_id)
);
CREATE INDEX idx_mkt_account_team_lookup ON marketing.marketing_social_account_team(tenant_id,marketing_team_id,marketing_social_account_id);
-- Migration requires the table-owner role. Changes to RLS are transactional.
ALTER TABLE marketing.marketing_social_account NO FORCE ROW LEVEL SECURITY;
INSERT INTO marketing.marketing_social_account_team
 SELECT tenant_id,marketing_social_account_id,marketing_team_id
 FROM marketing.marketing_social_account WHERE marketing_team_id IS NOT NULL;
ALTER TABLE marketing.marketing_content NO FORCE ROW LEVEL SECURITY;
UPDATE marketing.marketing_content c SET external_post_id=a.external_account_id||'_'||c.external_post_id
 FROM marketing.marketing_social_account a
 WHERE c.tenant_id=a.tenant_id AND c.marketing_social_account_id=a.marketing_social_account_id
 AND c.platform='FACEBOOK' AND c.canonical_url LIKE '%/posts/%'
 AND c.external_post_id IS NOT NULL AND position('_' in c.external_post_id)=0;
ALTER TABLE marketing.marketing_content FORCE ROW LEVEL SECURITY;
ALTER TABLE marketing.marketing_social_account FORCE ROW LEVEL SECURITY;
ALTER TABLE marketing.marketing_social_account_team ENABLE ROW LEVEL SECURITY;
ALTER TABLE marketing.marketing_social_account_team FORCE ROW LEVEL SECURITY;
CREATE POLICY tenant_isolation_policy ON marketing.marketing_social_account_team
 USING (tenant_id=security.current_tenant_id()) WITH CHECK (tenant_id=security.current_tenant_id());
ALTER TABLE marketing.marketing_social_account DROP CONSTRAINT ck_mkt_social_account_platform;
ALTER TABLE marketing.marketing_social_account ADD CONSTRAINT ck_mkt_social_account_platform CHECK (platform IN ('FACEBOOK','INSTAGRAM','TIKTOK','YOUTUBE','OTHER'));
ALTER TABLE marketing.marketing_content DROP CONSTRAINT ck_mkt_content_platform;
ALTER TABLE marketing.marketing_content ADD CONSTRAINT ck_mkt_content_platform CHECK (platform IN ('FACEBOOK','INSTAGRAM','TIKTOK','YOUTUBE','OTHER'));
