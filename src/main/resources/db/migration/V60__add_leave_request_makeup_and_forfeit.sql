alter table training.leave_request
    add column if not exists makeup_class_session_id uuid null references training.class_session(class_session_id),
    add column if not exists student_enrollment_id uuid null references training.student_enrollment(student_enrollment_id),
    add column if not exists accept_forfeit boolean not null default false;

drop index if exists training.uk_leave_request_pending_person_session_purpose;

create index if not exists idx_leave_request_makeup_session
    on training.leave_request(makeup_class_session_id)
    where makeup_class_session_id is not null;

create unique index if not exists uk_leave_request_active_person_session_purpose
    on training.leave_request(person_id, class_session_id, purpose)
    where status in ('PENDING', 'APPROVED');
