DO $$ BEGIN IF current_database() !~ '^taeklink_v7_test_' THEN RAISE EXCEPTION 'Test DB required'; END IF; END $$;
INSERT INTO security.users(user_id,phone_number,password_hash,user_status,created_at,updated_at) VALUES ('00000000-0000-0000-0000-000000000085','0900000002','disabled','ACTIVE',now(),now());
INSERT INTO security.role(role_id,name,tenant_id) SELECT 'SYSTEM_ADMIN','System Admin',tenant_id FROM core.tenant ON CONFLICT DO NOTHING;
INSERT INTO core.tenant_membership(tenant_membership_id,tenant_id,user_id) SELECT gen_random_uuid(),tenant_id,'00000000-0000-0000-0000-000000000085' FROM core.tenant;
INSERT INTO security.user_role(tenant_id,user_id,role_id) SELECT tenant_id,'00000000-0000-0000-0000-000000000085','SYSTEM_ADMIN' FROM core.tenant;
