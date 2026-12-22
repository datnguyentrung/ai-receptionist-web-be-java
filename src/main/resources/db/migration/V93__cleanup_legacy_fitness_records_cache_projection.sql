-- Cleanup legacy ProjectionType enum value removed from code (FITNESS_RECORDS_CACHE)
-- so ProjectionOutboxService.claimReadyJobs() never fails with IllegalArgumentException on valueOf().
UPDATE infrastructure.projection_outbox
SET status = 'DONE',
    processed_revision = revision,
    locked_by = NULL,
    locked_at = NULL,
    last_error = 'Migrated: legacy projection type FITNESS_RECORDS_CACHE removed',
    processed_at = NOW(),
    updated_at = NOW()
WHERE projection_type = 'FITNESS_RECORDS_CACHE'
  AND status <> 'DONE';
