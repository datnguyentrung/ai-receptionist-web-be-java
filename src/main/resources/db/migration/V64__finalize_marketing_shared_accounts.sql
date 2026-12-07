-- V63 has copied credentials; missing aliases were reported by account ID for manual entry.
ALTER TABLE marketing.marketing_social_account DROP CONSTRAINT fk_mkt_account_team_tenant;
DROP INDEX marketing.idx_mkt_account_tenant_team;
ALTER TABLE marketing.marketing_social_account DROP COLUMN marketing_team_id;
ALTER TABLE marketing.marketing_social_account DROP COLUMN credential_ref;
-- Fail safely if historical URL aliases represent duplicate posts; do not delete history.
-- Check and resolve any duplicates before deployment using the documented preflight query.
CREATE UNIQUE INDEX uk_mkt_content_account_post ON marketing.marketing_content(tenant_id,marketing_social_account_id,external_post_id)
 WHERE marketing_social_account_id IS NOT NULL AND external_post_id IS NOT NULL;
