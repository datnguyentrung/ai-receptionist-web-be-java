ALTER TABLE crm.lead
    ADD COLUMN IF NOT EXISTS assigned_person_id UUID REFERENCES core.person(person_id);

WITH links AS (
    SELECT tenant_id, user_id, (array_agg(DISTINCT person_id))[1] AS person_id
    FROM core.user_person
    WHERE active
    GROUP BY tenant_id, user_id
    HAVING count(DISTINCT person_id) = 1
)
UPDATE crm.lead l
SET assigned_person_id = l2.person_id
FROM links l2
WHERE l.tenant_id = l2.tenant_id
  AND l.assigned_user_id = l2.user_id
  AND l.assigned_person_id IS NULL;

CREATE INDEX IF NOT EXISTS idx_crm_lead_assigned_person_status_follow_up
    ON crm.lead (assigned_person_id, status, next_follow_up_at);
