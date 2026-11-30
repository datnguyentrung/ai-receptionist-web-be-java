-- Chạy MỘT LẦN sau migration tạo 8 bảng, thêm 4 cột Lead, và tạo index/constraint JPA.
-- PostgreSQL. Kiểm tra tên schema/table thực tế trước khi áp dụng. Không phải migration tạo bảng.
-- Chỉ dùng trên môi trường staging trước; nếu chạy Flyway hãy đặt vào migration version phù hợp.
BEGIN;

-- Các khóa ứng viên để FK kép chống liên kết chéo tenant. PK UUID vẫn được giữ nguyên.
CREATE UNIQUE INDEX uk_mkt_team_tenant_id ON marketing.marketing_team (tenant_id, marketing_team_id);
CREATE UNIQUE INDEX uk_mkt_content_tenant_id ON marketing.marketing_content (tenant_id, marketing_content_id);
CREATE UNIQUE INDEX uk_mkt_account_tenant_id_platform ON marketing.marketing_social_account (tenant_id, marketing_social_account_id, platform);
CREATE UNIQUE INDEX uk_crm_lead_tenant_id_mkt ON crm.lead (tenant_id, lead_id);

-- Một thành viên hoạt động trên mỗi cặp team/user, và tối đa một trưởng nhóm đang hoạt động.
-- Cho phép lưu nhiều lần gia nhập/rời nhóm. Service bảo đảm các khoảng lịch sử không chồng nhau.
CREATE UNIQUE INDEX uk_mkt_member_active ON marketing.marketing_team_member (tenant_id, marketing_team_id, user_id) WHERE left_at IS NULL;
CREATE UNIQUE INDEX uk_mkt_member_active_leader ON marketing.marketing_team_member (tenant_id, marketing_team_id) WHERE left_at IS NULL AND role = 'LEADER';

-- Unique KPI theo phạm vi, kể cả khi FK đối tượng là NULL.
-- Kiểm tra kỳ chồng lấn cùng scope/đối tượng/target_type/period_type ở Service trong transaction.
CREATE UNIQUE INDEX uk_mkt_target_tenant_period ON marketing.marketing_target (tenant_id, target_type, period_type, period_start, period_end) WHERE scope = 'TENANT';
CREATE UNIQUE INDEX uk_mkt_target_default_period ON marketing.marketing_target (tenant_id, target_type, period_type, period_start, period_end) WHERE scope = 'USER_DEFAULT';
CREATE UNIQUE INDEX uk_mkt_target_team_period ON marketing.marketing_target (tenant_id, marketing_team_id, target_type, period_type, period_start, period_end) WHERE scope = 'TEAM';
CREATE UNIQUE INDEX uk_mkt_target_user_period ON marketing.marketing_target (tenant_id, user_id, target_type, period_type, period_start, period_end) WHERE scope = 'USER';

-- Thay index thông thường bằng partial index cho tác vụ tìm bản ghi đến hạn.
-- Nếu Hibernate tự tạo lại index trong lần update schema sau, chuyển sang ddl-auto=validate.
DROP INDEX IF EXISTS marketing.idx_mkt_content_next_sync;
CREATE INDEX idx_mkt_content_next_sync ON marketing.marketing_content (next_sync_at) WHERE next_sync_at IS NOT NULL;

-- Bảo vệ tenant_id và các liên kết; FK toàn cục của JPA không đủ để ngăn tham chiếu chéo tenant.
-- core.tenant_membership có unique (tenant_id,user_id) theo source gốc.
ALTER TABLE marketing.marketing_team ADD CONSTRAINT fk_mkt_team_tenant FOREIGN KEY (tenant_id) REFERENCES core.tenant (tenant_id);
ALTER TABLE marketing.marketing_team_member
    ADD CONSTRAINT fk_mkt_member_team_tenant FOREIGN KEY (tenant_id,marketing_team_id) REFERENCES marketing.marketing_team (tenant_id,marketing_team_id),
    ADD CONSTRAINT fk_mkt_member_membership FOREIGN KEY (tenant_id,user_id) REFERENCES core.tenant_membership (tenant_id,user_id);
ALTER TABLE marketing.marketing_social_account
    ADD CONSTRAINT fk_mkt_account_tenant FOREIGN KEY (tenant_id) REFERENCES core.tenant (tenant_id),
    ADD CONSTRAINT fk_mkt_account_team_tenant FOREIGN KEY (tenant_id,marketing_team_id) REFERENCES marketing.marketing_team (tenant_id,marketing_team_id);
ALTER TABLE marketing.marketing_content
    ADD CONSTRAINT fk_mkt_content_team_tenant FOREIGN KEY (tenant_id,marketing_team_id) REFERENCES marketing.marketing_team (tenant_id,marketing_team_id),
    ADD CONSTRAINT fk_mkt_content_account_platform FOREIGN KEY (tenant_id,marketing_social_account_id,platform) REFERENCES marketing.marketing_social_account (tenant_id,marketing_social_account_id,platform),
    ADD CONSTRAINT fk_mkt_content_primary_membership FOREIGN KEY (tenant_id,primary_user_id) REFERENCES core.tenant_membership (tenant_id,user_id);
ALTER TABLE marketing.marketing_content_contributor
    ADD CONSTRAINT fk_mkt_contrib_content_tenant FOREIGN KEY (tenant_id,marketing_content_id) REFERENCES marketing.marketing_content (tenant_id,marketing_content_id),
    ADD CONSTRAINT fk_mkt_contrib_membership FOREIGN KEY (tenant_id,user_id) REFERENCES core.tenant_membership (tenant_id,user_id);
ALTER TABLE marketing.marketing_content_metric_snapshot
    ADD CONSTRAINT fk_mkt_snapshot_content_tenant FOREIGN KEY (tenant_id,marketing_content_id) REFERENCES marketing.marketing_content (tenant_id,marketing_content_id);
ALTER TABLE marketing.marketing_referral_event
    ADD CONSTRAINT fk_mkt_ref_tenant FOREIGN KEY (tenant_id) REFERENCES core.tenant (tenant_id),
    ADD CONSTRAINT fk_mkt_ref_membership FOREIGN KEY (tenant_id,referrer_user_id) REFERENCES core.tenant_membership (tenant_id,user_id),
    ADD CONSTRAINT fk_mkt_ref_team_tenant FOREIGN KEY (tenant_id,marketing_team_id) REFERENCES marketing.marketing_team (tenant_id,marketing_team_id),
    ADD CONSTRAINT fk_mkt_ref_lead_tenant FOREIGN KEY (tenant_id,lead_id) REFERENCES crm.lead (tenant_id,lead_id);
ALTER TABLE marketing.marketing_target
    ADD CONSTRAINT fk_mkt_target_tenant FOREIGN KEY (tenant_id) REFERENCES core.tenant (tenant_id),
    ADD CONSTRAINT fk_mkt_target_team_tenant FOREIGN KEY (tenant_id,marketing_team_id) REFERENCES marketing.marketing_team (tenant_id,marketing_team_id),
    ADD CONSTRAINT fk_mkt_target_membership FOREIGN KEY (tenant_id,user_id) REFERENCES core.tenant_membership (tenant_id,user_id);
ALTER TABLE crm.lead
    ADD CONSTRAINT fk_crm_lead_mkt_ref_membership FOREIGN KEY (tenant_id,referred_by_user_id) REFERENCES core.tenant_membership (tenant_id,user_id),
    ADD CONSTRAINT fk_crm_lead_mkt_content_tenant FOREIGN KEY (tenant_id,marketing_content_id) REFERENCES marketing.marketing_content (tenant_id,marketing_content_id);
COMMIT;
