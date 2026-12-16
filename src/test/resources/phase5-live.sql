\set ON_ERROR_STOP on
BEGIN;
DO $$ BEGIN
 IF current_database() !~ '^taeklink_v7_test_' OR inet_server_addr() <> '127.0.0.1' THEN
  RAISE EXCEPTION 'Dedicated loopback test database required';
 END IF;
END $$;
CREATE EXTENSION IF NOT EXISTS pgcrypto;
INSERT INTO security.users(user_id,phone_number,password_hash,user_status,created_at,updated_at)
SELECT gen_random_uuid(),phone,crypt(:'password',gen_salt('bf')),'ACTIVE',now(),now()
FROM (VALUES (:'student'),(:'coach')) s(phone);
INSERT INTO core.tenant_membership(tenant_membership_id,tenant_id,user_id)
SELECT gen_random_uuid(),:'tenant',user_id FROM security.users WHERE phone_number IN (:'student',:'coach');
INSERT INTO security.role(tenant_id,role_id,name) VALUES (:'tenant','COACH','Test coach'),(:'tenant','STUDENT','Test student') ON CONFLICT DO NOTHING;
INSERT INTO security.user_role(tenant_id,user_id,role_id)
SELECT :'tenant',user_id,CASE WHEN phone_number=:'coach' THEN 'COACH' ELSE 'STUDENT' END FROM security.users WHERE phone_number IN (:'student',:'coach');
INSERT INTO game.game_v7_quiz_question(question_id,tenant_id,group_name,question_type,difficulty,prompt,options_json,correct_answer_json,approval_status)
SELECT gen_random_uuid(),:'tenant','CENTER_KNOWLEDGE','TRUE_FALSE','EASY','[TEST] ' || n || ' = ' || n || '?',
'[{"id":"TRUE","label":"True"},{"id":"FALSE","label":"False"}]','{"optionId":"TRUE"}','APPROVED'
FROM generate_series(1,3) n WHERE NOT EXISTS (SELECT 1 FROM game.game_v7_quiz_question WHERE tenant_id=:'tenant' AND prompt LIKE '[TEST]%');
SELECT gen_random_uuid() schedule,gen_random_uuid() course,gen_random_uuid() link,gen_random_uuid() session, (random()*100000000)::bigint branch \gset
INSERT INTO core.branch(branch_id,tenant_id,name,address,opened_date,status,created_at,updated_at)
VALUES (:branch,:'tenant','TEST '||:branch,'TEST',current_date,'OPERATING',now(),now());
INSERT INTO catalog.class_schedule(schedule_id,branch_id,weekday,status,start_time,end_time,tenant_id)
VALUES (:'schedule',:branch,'MONDAY','ACTIVE','10:00','11:00',:'tenant');
INSERT INTO catalog.course(course_id,capacity,tenant_id,level,name,updated_at,created_at,status)
VALUES (:'course',2,:'tenant','BASIC','TEST '||:branch,now(),now(),'ACTIVE');
INSERT INTO catalog.course_schedule(course_id,course_schedule_id,class_schedule_id,start_date,status,tenant_id)
VALUES (:'course',:'link',:'schedule',current_date,'ACTIVE',:'tenant');
INSERT INTO training.class_session(start_time,is_attendance_closed,status,session_date,course_id,schedule_branch_id,schedule_weekday,schedule_level,class_session_id,schedule_location,course_schedule_id,tenant_id,schedule_snapshot_id,end_time)
VALUES ('10:00',false,'ACTIVE',(now() at time zone 'Asia/Ho_Chi_Minh')::date,:'course',:branch,'MONDAY','BASIC',:'session','INDOOR',:'link',:'tenant',:'schedule','11:00');
COMMIT;
SELECT :'session';
