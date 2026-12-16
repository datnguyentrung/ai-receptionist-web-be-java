DO $$ BEGIN IF current_database() <> 'taeklink_v7_test_phase5' THEN RAISE EXCEPTION 'Wrong DB'; END IF; END $$;
ALTER TABLE crm.lead ADD COLUMN IF NOT EXISTS referred_by_user_id UUID REFERENCES security.users(user_id);
ALTER TABLE marketing.marketing_referral_event ADD COLUMN IF NOT EXISTS referrer_user_id UUID REFERENCES security.users(user_id);
ALTER TABLE marketing.marketing_target ADD COLUMN IF NOT EXISTS user_id UUID REFERENCES security.users(user_id);
ALTER TABLE finance.wallet_top_up_request ALTER COLUMN proof_sha256 TYPE varchar(64);
