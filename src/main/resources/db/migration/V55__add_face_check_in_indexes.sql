-- V55: Indexes for face check-in vector search and daily attendance context lookup.

CREATE INDEX IF NOT EXISTS idx_person_face_embedding_hnsw
    ON core.person USING hnsw (face_embedding vector_cosine_ops)
    WHERE face_embedding IS NOT NULL AND status = 'ACTIVE';

CREATE INDEX IF NOT EXISTS idx_course_staff_assignment_staff_active_period
    ON training.course_staff_assignment(staff_person_id, start_date, end_date)
    WHERE assignment_status = 'ACTIVE';

CREATE INDEX IF NOT EXISTS idx_student_enrollment_student_active_period
    ON training.student_enrollment(student_person_id, start_date, end_date)
    WHERE status = 'ACTIVE';
