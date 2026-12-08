-- Historical intake is unknown: deliberately no DEFAULT and no inferred backfill.
ALTER TABLE crm.lead ADD COLUMN intake_channel VARCHAR(30);
ALTER TABLE crm.lead ADD COLUMN tbot_conversation_id UUID;
ALTER TABLE crm.lead ADD CONSTRAINT ck_crm_lead_intake_channel
    CHECK (intake_channel IS NULL OR intake_channel IN ('TBOT', 'STAFF_APP'));
COMMENT ON COLUMN crm.lead.tbot_conversation_id IS
    'Reserved, nullable UUID. No conversation FK or assignment workflow is implemented yet.';
CREATE INDEX idx_crm_lead_intake_created ON crm.lead(tenant_id,intake_channel,created_at);
CREATE INDEX idx_crm_lead_identity_candidates ON crm.lead(tenant_id,birth_date);

CREATE FUNCTION crm.retain_lead_intake_channel() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF NEW.intake_channel IS DISTINCT FROM OLD.intake_channel THEN
        RAISE EXCEPTION 'Lead intake channel is immutable' USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;
CREATE TRIGGER trg_crm_lead_retain_intake BEFORE UPDATE ON crm.lead
FOR EACH ROW EXECUTE FUNCTION crm.retain_lead_intake_channel();
