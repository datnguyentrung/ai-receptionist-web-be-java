DROP INDEX IF EXISTS crm.idx_crm_lead_mkt_channel_created;

ALTER TABLE crm.lead
    DROP CONSTRAINT IF EXISTS ck_crm_lead_registration_channel,
    DROP COLUMN IF EXISTS registration_channel;
