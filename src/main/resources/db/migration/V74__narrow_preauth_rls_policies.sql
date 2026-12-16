-- ============================================================================
-- V74: Narrow pre-auth RLS policies (replace any broad NULL-tenant workaround)
-- - Drops phase5_preauth_null_tenant if present on all 5 tables
-- - Keeps strict tenant_id = security.current_tenant_id() on role tables
-- - Scopes pre-auth reads/writes on core.tenant_membership and security.auth_session
--   to the authenticated user_id or exact refresh_token_hash in session settings
-- ============================================================================

DROP POLICY IF EXISTS phase5_preauth_null_tenant ON core.tenant_membership;
DROP POLICY IF EXISTS phase5_preauth_null_tenant ON security.auth_session;
DROP POLICY IF EXISTS phase5_preauth_null_tenant ON security.role;
DROP POLICY IF EXISTS phase5_preauth_null_tenant ON security.role_permission;
DROP POLICY IF EXISTS phase5_preauth_null_tenant ON security.user_role;

DROP POLICY IF EXISTS tenant_isolation_policy ON core.tenant_membership;
CREATE POLICY tenant_isolation_policy ON core.tenant_membership
    USING (
        tenant_id = security.current_tenant_id()
        OR (
            security.current_tenant_id() IS NULL
            AND user_id = NULLIF(current_setting('app.preauth_user_id', true), '')::uuid
        )
    )
    WITH CHECK (
        tenant_id = security.current_tenant_id()
    );

DROP POLICY IF EXISTS tenant_isolation_policy ON security.auth_session;
CREATE POLICY tenant_isolation_policy ON security.auth_session
    USING (
        tenant_id = security.current_tenant_id()
        OR (
            security.current_tenant_id() IS NULL
            AND (
                user_id = NULLIF(current_setting('app.preauth_user_id', true), '')::uuid
                OR refresh_token_hash = NULLIF(current_setting('app.preauth_token_hash', true), '')
                OR refresh_token_hash = NULLIF(current_setting('app.preauth_next_token_hash', true), '')
            )
        )
    )
    WITH CHECK (
        tenant_id = security.current_tenant_id()
        OR (
            security.current_tenant_id() IS NULL
            AND (
                user_id = NULLIF(current_setting('app.preauth_user_id', true), '')::uuid
                OR refresh_token_hash = NULLIF(current_setting('app.preauth_token_hash', true), '')
                OR refresh_token_hash = NULLIF(current_setting('app.preauth_next_token_hash', true), '')
            )
        )
    );
