-- One-time grant. Subsequent administrator edits are preserved by startup.
WITH granted AS (
    INSERT INTO security.role_permission (tenant_id, role_id, permission_id)
    SELECT r.tenant_id, r.role_id, p.permission_id
    FROM security.role r CROSS JOIN security.permission p
    WHERE r.tenant_id = '00000000-0000-4000-8000-000000000001'::uuid
      AND r.role_id = 'GUARDIAN' AND p.code = 'LEAVE_REQUEST_CREATE'
    ON CONFLICT DO NOTHING
    RETURNING tenant_id, role_id
)
UPDATE security.role r SET permission_version = r.permission_version + 1
WHERE EXISTS (SELECT 1 FROM granted g WHERE g.tenant_id = r.tenant_id AND g.role_id = r.role_id);
