-- Hibernate joins the collection by the globally unique account PK. The database
-- supplies the tenant for new link rows; existing composite FKs and RLS still
-- reject links to an account/team belonging to another tenant.
ALTER TABLE marketing.marketing_social_account_team
    ALTER COLUMN tenant_id SET DEFAULT security.current_tenant_id();
