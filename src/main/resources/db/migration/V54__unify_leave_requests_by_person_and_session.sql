-- The legacy leave/makeup workflow is intentionally retired; no request history is retained.
delete from training.student_session_booking where leave_request_id is not null;
delete from training.leave_request;

alter table training.leave_request drop constraint if exists chk_leave_request_business_rule;
alter table training.leave_request drop column if exists requester_type;
alter table training.leave_request drop column if exists leave_date;
alter table training.leave_request drop column if exists makeup_class_session_id;
alter table training.leave_request rename column leave_class_session_id to class_session_id;
alter table training.leave_request rename column leave_context to reason;
alter table training.leave_request add column purpose varchar(20) not null default 'LEAVE';
alter table training.leave_request alter column class_session_id set not null;
alter table training.leave_request alter column purpose drop default;
alter table training.leave_request add constraint ck_leave_request_purpose
    check (purpose in ('EARLY_LEAVE', 'LEAVE', 'MAKEUP'));
drop index if exists training.idx_leave_request_type_status;
drop index if exists training.idx_leave_request_leave_date;
drop index if exists training.idx_leave_request_leave_session;
drop index if exists training.idx_leave_request_makeup_session;
create index if not exists idx_leave_request_person_session_status
    on training.leave_request(person_id, class_session_id, status);
create unique index if not exists uk_leave_request_pending_person_session_purpose
    on training.leave_request(person_id, class_session_id, purpose) where status = 'PENDING';
