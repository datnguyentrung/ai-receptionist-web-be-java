-- Marketing foundation. Existing CRM rows are preserved.

CREATE SCHEMA IF NOT EXISTS marketing;

CREATE TABLE marketing.marketing_team (
    tenant_id UUID NOT NULL,
    marketing_team_id UUID NOT NULL PRIMARY KEY,
    name VARCHAR(100) NOT NULL,
    description VARCHAR(500),
    status VARCHAR(30) NOT NULL,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL,
    version BIGINT NOT NULL,
    CONSTRAINT uk_mkt_team_tenant_name UNIQUE (tenant_id, name)
);

CREATE TABLE marketing.marketing_team_member (
    tenant_id UUID NOT NULL,
    marketing_team_member_id UUID NOT NULL PRIMARY KEY,
    marketing_team_id UUID NOT NULL REFERENCES marketing.marketing_team(marketing_team_id),
    user_id UUID NOT NULL REFERENCES security.users(user_id),
    role VARCHAR(30) NOT NULL,
    joined_at TIMESTAMP NOT NULL,
    left_at TIMESTAMP,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL,
    version BIGINT NOT NULL,
    CONSTRAINT ck_marketing_team_member CHECK ((left_at IS NULL OR left_at > joined_at))
);

CREATE TABLE marketing.marketing_social_account (
    tenant_id UUID NOT NULL,
    marketing_social_account_id UUID NOT NULL PRIMARY KEY,
    platform VARCHAR(30) NOT NULL,
    external_account_id VARCHAR(255) NOT NULL,
    display_name VARCHAR(150) NOT NULL,
    marketing_team_id UUID REFERENCES marketing.marketing_team(marketing_team_id),
    credential_ref VARCHAR(255),
    active BOOLEAN NOT NULL,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL,
    version BIGINT NOT NULL,
    CONSTRAINT uk_mkt_account_external UNIQUE (tenant_id, platform, external_account_id)
);

CREATE TABLE marketing.marketing_content (
    tenant_id UUID NOT NULL,
    marketing_content_id UUID NOT NULL PRIMARY KEY,
    marketing_team_id UUID REFERENCES marketing.marketing_team(marketing_team_id),
    marketing_social_account_id UUID REFERENCES marketing.marketing_social_account(marketing_social_account_id),
    primary_user_id UUID NOT NULL REFERENCES security.users(user_id),
    platform VARCHAR(30) NOT NULL,
    content_type VARCHAR(30) NOT NULL,
    external_post_id VARCHAR(255),
    canonical_url VARCHAR(2048) NOT NULL,
    url_hash VARCHAR(64) NOT NULL,
    title VARCHAR(255) NOT NULL,
    thumbnail_url VARCHAR(2048),
    note VARCHAR(1000),
    published_at TIMESTAMP NOT NULL,
    status VARCHAR(30) NOT NULL,
    view_count BIGINT,
    like_count BIGINT,
    comment_count BIGINT,
    share_count BIGINT,
    reach_count BIGINT,
    sync_status VARCHAR(30) NOT NULL,
    last_synced_at TIMESTAMP,
    next_sync_at TIMESTAMP,
    sync_failure_count INTEGER NOT NULL,
    last_sync_error VARCHAR(100),
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL,
    version BIGINT NOT NULL,
    CONSTRAINT uk_mkt_content_external UNIQUE (tenant_id, platform, external_post_id),
    CONSTRAINT uk_mkt_content_url_hash UNIQUE (tenant_id, platform, url_hash),
    CONSTRAINT ck_marketing_content CHECK (((view_count IS NULL OR view_count >= 0) AND (like_count IS NULL OR like_count >= 0) AND (comment_count IS NULL OR comment_count >= 0) AND (share_count IS NULL OR share_count >= 0) AND (reach_count IS NULL OR reach_count >= 0)) AND (sync_failure_count >= 0))
);

CREATE TABLE marketing.marketing_content_contributor (
    tenant_id UUID NOT NULL,
    marketing_content_contributor_id UUID NOT NULL PRIMARY KEY,
    marketing_content_id UUID NOT NULL REFERENCES marketing.marketing_content(marketing_content_id),
    user_id UUID NOT NULL REFERENCES security.users(user_id),
    created_at TIMESTAMP NOT NULL,
    CONSTRAINT uk_mkt_contributor_content_user UNIQUE (tenant_id, marketing_content_id, user_id)
);

CREATE TABLE marketing.marketing_content_metric_snapshot (
    tenant_id UUID NOT NULL,
    marketing_content_metric_snapshot_id UUID NOT NULL PRIMARY KEY,
    marketing_content_id UUID NOT NULL REFERENCES marketing.marketing_content(marketing_content_id),
    captured_at TIMESTAMP NOT NULL,
    view_count BIGINT,
    like_count BIGINT,
    comment_count BIGINT,
    share_count BIGINT,
    reach_count BIGINT,
    CONSTRAINT uk_mkt_snapshot_content_time UNIQUE (tenant_id, marketing_content_id, captured_at),
    CONSTRAINT ck_marketing_content_metric_snapshot CHECK (((view_count IS NULL OR view_count >= 0) AND (like_count IS NULL OR like_count >= 0) AND (comment_count IS NULL OR comment_count >= 0) AND (share_count IS NULL OR share_count >= 0) AND (reach_count IS NULL OR reach_count >= 0)))
);

CREATE TABLE marketing.marketing_referral_event (
    tenant_id UUID NOT NULL,
    marketing_referral_event_id UUID NOT NULL PRIMARY KEY,
    referrer_user_id UUID REFERENCES security.users(user_id),
    marketing_team_id UUID REFERENCES marketing.marketing_team(marketing_team_id),
    visitor_id UUID NOT NULL,
    visit_id UUID NOT NULL,
    event_type VARCHAR(30) NOT NULL,
    lead_id UUID REFERENCES crm.lead(lead_id),
    event_key VARCHAR(80) NOT NULL,
    occurred_at TIMESTAMP NOT NULL,
    CONSTRAINT uk_mkt_ref_event_key UNIQUE (tenant_id, event_key),
    CONSTRAINT ck_marketing_referral_event CHECK (((event_type = 'LEAD_CREATED' AND lead_id IS NOT NULL) OR (event_type IN ('VISIT', 'CHAT_STARTED') AND lead_id IS NULL)))
);

CREATE TABLE marketing.marketing_target (
    tenant_id UUID NOT NULL,
    marketing_target_id UUID NOT NULL PRIMARY KEY,
    scope VARCHAR(30) NOT NULL,
    marketing_team_id UUID REFERENCES marketing.marketing_team(marketing_team_id),
    user_id UUID REFERENCES security.users(user_id),
    target_type VARCHAR(30) NOT NULL,
    period_type VARCHAR(30) NOT NULL,
    period_start DATE NOT NULL,
    period_end DATE NOT NULL,
    target_value INTEGER NOT NULL,
    created_at TIMESTAMP NOT NULL,
    updated_at TIMESTAMP NOT NULL,
    version BIGINT NOT NULL,
    CONSTRAINT ck_marketing_target CHECK ((period_end > period_start) AND (target_value > 0) AND ((scope IN ('TENANT','USER_DEFAULT') AND marketing_team_id IS NULL AND user_id IS NULL) OR (scope = 'TEAM' AND marketing_team_id IS NOT NULL AND user_id IS NULL) OR (scope = 'USER' AND user_id IS NOT NULL AND marketing_team_id IS NULL)))
);



CREATE INDEX idx_mkt_content_tenant_published ON marketing.marketing_content (tenant_id,published_at);

CREATE INDEX idx_mkt_content_team_published ON marketing.marketing_content (tenant_id,marketing_team_id,published_at);

CREATE INDEX idx_mkt_content_user_published ON marketing.marketing_content (tenant_id,primary_user_id,published_at);

CREATE INDEX idx_mkt_content_platform_published ON marketing.marketing_content (tenant_id,platform,published_at);

CREATE INDEX idx_mkt_content_account ON marketing.marketing_content (tenant_id,marketing_social_account_id);



CREATE INDEX idx_mkt_contributor_user ON marketing.marketing_content_contributor (tenant_id,user_id,marketing_content_id);





CREATE INDEX idx_mkt_ref_event_time ON marketing.marketing_referral_event (tenant_id,event_type,occurred_at);

CREATE INDEX idx_mkt_ref_user_event_time ON marketing.marketing_referral_event (tenant_id,referrer_user_id,event_type,occurred_at);

CREATE INDEX idx_mkt_ref_visitor_time ON marketing.marketing_referral_event (tenant_id,visitor_id,occurred_at);

CREATE INDEX idx_mkt_ref_visit ON marketing.marketing_referral_event (tenant_id,visit_id);

CREATE INDEX idx_mkt_ref_team_event_time ON marketing.marketing_referral_event (tenant_id,marketing_team_id,event_type,occurred_at);

CREATE INDEX idx_mkt_ref_lead ON marketing.marketing_referral_event (tenant_id,lead_id);



CREATE INDEX idx_mkt_account_tenant_active ON marketing.marketing_social_account (tenant_id,active,platform);

CREATE INDEX idx_mkt_account_tenant_team ON marketing.marketing_social_account (tenant_id,marketing_team_id);



CREATE INDEX idx_mkt_target_scope_period ON marketing.marketing_target (tenant_id,scope,target_type,period_type,period_start,period_end);



CREATE INDEX idx_mkt_team_tenant_status ON marketing.marketing_team (tenant_id,status);



CREATE INDEX idx_mkt_member_user_history ON marketing.marketing_team_member (tenant_id,user_id,joined_at);

CREATE INDEX idx_mkt_member_team_history ON marketing.marketing_team_member (tenant_id,marketing_team_id,joined_at);

ALTER TABLE crm.lead
 ADD COLUMN referred_by_user_id UUID,
 ADD COLUMN acquisition_source VARCHAR(30),
 ADD COLUMN registration_channel VARCHAR(30),
 ADD COLUMN marketing_content_id UUID;

CREATE INDEX idx_crm_lead_mkt_referrer_created ON crm.lead(tenant_id,referred_by_user_id,created_at);

CREATE INDEX idx_crm_lead_mkt_source_created ON crm.lead(tenant_id,acquisition_source,created_at);

CREATE INDEX idx_crm_lead_mkt_channel_created ON crm.lead(tenant_id,registration_channel,created_at);

CREATE INDEX idx_crm_lead_mkt_content_created ON crm.lead(tenant_id,marketing_content_id,created_at);

-- Chạy MỘT LẦN sau migration tạo 8 bảng, thêm 4 cột Lead, và tạo index/constraint JPA.
-- PostgreSQL. Kiểm tra tên schema/table thực tế trước khi áp dụng. Không phải migration tạo bảng.
-- Chỉ dùng trên môi trường staging trước; nếu chạy Flyway hãy đặt vào migration version phù hợp.


-- Các khóa ứng viên để FK kép chống liên kết chéo tenant. PK UUID vẫn được giữ nguyên.
CREATE UNIQUE INDEX uk_mkt_team_tenant_id ON marketing.marketing_team (tenant_id, marketing_team_id);
CREATE UNIQUE INDEX uk_mkt_content_tenant_id ON marketing.marketing_content (tenant_id, marketing_content_id);
CREATE UNIQUE INDEX uk_mkt_account_tenant_id_platform ON marketing.marketing_social_account (tenant_id, marketing_social_account_id, platform);
-- Reuse V42 uk_crm_lead_tenant_id; no duplicate candidate key.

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
CREATE INDEX idx_mkt_content_next_sync ON marketing.marketing_content (tenant_id,next_sync_at) WHERE next_sync_at IS NOT NULL;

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



ALTER TABLE marketing.marketing_content ENABLE ROW LEVEL SECURITY;
ALTER TABLE marketing.marketing_content FORCE ROW LEVEL SECURITY;
CREATE POLICY tenant_isolation_policy ON marketing.marketing_content
 USING (tenant_id = security.current_tenant_id()) WITH CHECK (tenant_id = security.current_tenant_id());

ALTER TABLE marketing.marketing_content_contributor ENABLE ROW LEVEL SECURITY;
ALTER TABLE marketing.marketing_content_contributor FORCE ROW LEVEL SECURITY;
CREATE POLICY tenant_isolation_policy ON marketing.marketing_content_contributor
 USING (tenant_id = security.current_tenant_id()) WITH CHECK (tenant_id = security.current_tenant_id());

ALTER TABLE marketing.marketing_content_metric_snapshot ENABLE ROW LEVEL SECURITY;
ALTER TABLE marketing.marketing_content_metric_snapshot FORCE ROW LEVEL SECURITY;
CREATE POLICY tenant_isolation_policy ON marketing.marketing_content_metric_snapshot
 USING (tenant_id = security.current_tenant_id()) WITH CHECK (tenant_id = security.current_tenant_id());

ALTER TABLE marketing.marketing_referral_event ENABLE ROW LEVEL SECURITY;
ALTER TABLE marketing.marketing_referral_event FORCE ROW LEVEL SECURITY;
CREATE POLICY tenant_isolation_policy ON marketing.marketing_referral_event
 USING (tenant_id = security.current_tenant_id()) WITH CHECK (tenant_id = security.current_tenant_id());

ALTER TABLE marketing.marketing_social_account ENABLE ROW LEVEL SECURITY;
ALTER TABLE marketing.marketing_social_account FORCE ROW LEVEL SECURITY;
CREATE POLICY tenant_isolation_policy ON marketing.marketing_social_account
 USING (tenant_id = security.current_tenant_id()) WITH CHECK (tenant_id = security.current_tenant_id());

ALTER TABLE marketing.marketing_target ENABLE ROW LEVEL SECURITY;
ALTER TABLE marketing.marketing_target FORCE ROW LEVEL SECURITY;
CREATE POLICY tenant_isolation_policy ON marketing.marketing_target
 USING (tenant_id = security.current_tenant_id()) WITH CHECK (tenant_id = security.current_tenant_id());

ALTER TABLE marketing.marketing_team ENABLE ROW LEVEL SECURITY;
ALTER TABLE marketing.marketing_team FORCE ROW LEVEL SECURITY;
CREATE POLICY tenant_isolation_policy ON marketing.marketing_team
 USING (tenant_id = security.current_tenant_id()) WITH CHECK (tenant_id = security.current_tenant_id());

ALTER TABLE marketing.marketing_team_member ENABLE ROW LEVEL SECURITY;
ALTER TABLE marketing.marketing_team_member FORCE ROW LEVEL SECURITY;
CREATE POLICY tenant_isolation_policy ON marketing.marketing_team_member
 USING (tenant_id = security.current_tenant_id()) WITH CHECK (tenant_id = security.current_tenant_id());
ALTER TABLE marketing.marketing_team_member ADD CONSTRAINT fk_marketing_team_member_tenant FOREIGN KEY (tenant_id) REFERENCES core.tenant(tenant_id);

ALTER TABLE marketing.marketing_content ADD CONSTRAINT fk_marketing_content_tenant FOREIGN KEY (tenant_id) REFERENCES core.tenant(tenant_id);

ALTER TABLE marketing.marketing_content_contributor ADD CONSTRAINT fk_marketing_content_contributor_tenant FOREIGN KEY (tenant_id) REFERENCES core.tenant(tenant_id);

ALTER TABLE marketing.marketing_content_metric_snapshot ADD CONSTRAINT fk_marketing_content_metric_snapshot_tenant FOREIGN KEY (tenant_id) REFERENCES core.tenant(tenant_id);

ALTER TABLE marketing.marketing_content ADD CONSTRAINT ck_mkt_content_platform CHECK (platform IN ('FACEBOOK','TIKTOK','YOUTUBE','OTHER'));

ALTER TABLE marketing.marketing_content ADD CONSTRAINT ck_mkt_content_content_type CHECK (content_type IN ('VIDEO','SHORT_VIDEO','ARTICLE','IMAGE','OTHER'));

ALTER TABLE marketing.marketing_content ADD CONSTRAINT ck_mkt_content_status CHECK (status IN ('PUBLISHED','UNAVAILABLE','DELETED','ARCHIVED'));

ALTER TABLE marketing.marketing_content ADD CONSTRAINT ck_mkt_content_sync_status CHECK (sync_status IN ('PENDING','SUCCESS','FAILED','UNSUPPORTED'));

ALTER TABLE marketing.marketing_referral_event ADD CONSTRAINT ck_mkt_referral_event_event_type CHECK (event_type IN ('VISIT','CHAT_STARTED','LEAD_CREATED'));

ALTER TABLE marketing.marketing_social_account ADD CONSTRAINT ck_mkt_social_account_platform CHECK (platform IN ('FACEBOOK','TIKTOK','YOUTUBE','OTHER'));

ALTER TABLE marketing.marketing_target ADD CONSTRAINT ck_mkt_target_scope CHECK (scope IN ('TENANT','TEAM','USER_DEFAULT','USER'));

ALTER TABLE marketing.marketing_target ADD CONSTRAINT ck_mkt_target_target_type CHECK (target_type IN ('CONTENT_PUBLISHED','LEAD_GENERATED','PAID_ENROLLMENT','CONTENT_PRIMARY','CONTENT_PARTICIPATED'));

ALTER TABLE marketing.marketing_target ADD CONSTRAINT ck_mkt_target_period_type CHECK (period_type IN ('WEEKLY','MONTHLY','QUARTERLY','CUSTOM'));

ALTER TABLE marketing.marketing_team ADD CONSTRAINT ck_mkt_team_status CHECK (status IN ('ACTIVE','INACTIVE'));

ALTER TABLE marketing.marketing_team_member ADD CONSTRAINT ck_mkt_team_member_role CHECK (role IN ('LEADER','MEMBER'));

ALTER TABLE crm.lead ADD CONSTRAINT ck_crm_lead_acquisition_source CHECK (acquisition_source IN ('FACEBOOK','TIKTOK','YOUTUBE','ZALO','REFERRAL','DIRECT','OTHER','UNKNOWN'));

ALTER TABLE crm.lead ADD CONSTRAINT ck_crm_lead_registration_channel CHECK (registration_channel IN ('CHATBOT','WEB_FORM','MANUAL','MOBILE_APP','FACEBOOK','TIKTOK','YOUTUBE','ZALO','DIRECT','OTHER'));
