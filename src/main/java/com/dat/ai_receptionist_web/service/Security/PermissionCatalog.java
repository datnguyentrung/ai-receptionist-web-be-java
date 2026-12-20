package com.dat.ai_receptionist_web.service.Security;

import com.dat.ai_receptionist_web.enums.Security.PermissionAction;
import com.dat.ai_receptionist_web.enums.Security.PermissionCategory;
import com.dat.ai_receptionist_web.enums.Security.PermissionClassification;
import com.dat.ai_receptionist_web.enums.Security.PermissionDefinition;
import org.springframework.stereotype.Component;

import java.util.*;

/**
 * Nguồn chân lý duy nhất cho metadata hiển thị (tiếng Việt), phân loại và phụ thuộc giữa các quyền.
 * Không lưu trùng lặp trong DB; mọi API và service kiểm tra quyền đều đọc từ catalog này.
 */
@Component
public class PermissionCatalog {

    public record ModelMeta(
            String model,
            String label,
            String description,
            PermissionCategory category,
            int modelOrder
    ) {
    }

    public record PermissionMeta(
            PermissionDefinition definition,
            String label,
            String description,
            PermissionClassification classification,
            int displayOrder,
            List<String> requires,
            List<String> recommended
    ) {
        public String code() {
            return definition.getCode();
        }

        public String model() {
            return definition.getModel();
        }

        public PermissionAction action() {
            return definition.getAction();
        }
    }

    private static final Set<String> PLATFORM_ONLY_CODES = Set.of(
            "TENANT_READ", "TENANT_CREATE", "TENANT_UPDATE"
    );

    private static final Set<String> INTERNAL_CODES = Set.of(
            "AUTH_SESSION_READ", "AUTH_SESSION_CREATE", "AUTH_SESSION_UPDATE", "AUTH_SESSION_DELETE",
            "PERMISSION_CREATE", "PERMISSION_UPDATE", "PERMISSION_DELETE",
            "WALLET_CREATE", "WALLET_UPDATE", "WALLET_DELETE",
            "WALLET_TRANSACTION_CREATE", "WALLET_TRANSACTION_UPDATE", "WALLET_TRANSACTION_DELETE",
            "WALLET_TOP_UP_CREATE",
            "COURSE_PURCHASE_UPDATE", "COURSE_PURCHASE_DELETE",
            "NOTIFICATION_CREATE", "NOTIFICATION_DELETE",
            "NOTIFICATION_RECIPIENT_READ", "NOTIFICATION_RECIPIENT_CREATE",
            "NOTIFICATION_RECIPIENT_UPDATE", "NOTIFICATION_RECIPIENT_DELETE",
            "CLASS_SCHEDULE_READ", "CLASS_SCHEDULE_CREATE", "CLASS_SCHEDULE_UPDATE", "CLASS_SCHEDULE_DELETE",
            "LEAVE_REQUEST_DELETE"
    );

    private final Map<String, ModelMeta> modelsByName;
    private final Map<String, PermissionMeta> permissionsByCode;
    private final List<PermissionMeta> orderedPermissions;

    public PermissionCatalog() {
        Map<String, ModelMeta> models = new LinkedHashMap<>();
        // 1. TRAINING
        regModel(models, "BRANCH", "Cơ sở / Chi nhánh", "Quản lý danh sách cơ sở tập luyện", PermissionCategory.TRAINING, 1);
        regModel(models, "COURSE", "Khóa học", "Quản lý khóa học và lịch học theo khóa", PermissionCategory.TRAINING, 2);
        regModel(models, "TRAINING_PLAN", "Gói học", "Quản lý các gói học phí theo khóa", PermissionCategory.TRAINING, 3);
        regModel(models, "TRAINING_PLAN_ADDON", "Tiện ích gói học", "Quản lý các tiện ích bổ sung cho gói học", PermissionCategory.TRAINING, 4);
        regModel(models, "CLASS_SESSION", "Buổi học", "Quản lý lịch buổi học và mở lại điểm danh", PermissionCategory.TRAINING, 5);
        regModel(models, "COURSE_STAFF_ASSIGNMENT", "Phân công HLV / Nhân sự", "Phân công huấn luyện viên và quản lý khóa học", PermissionCategory.TRAINING, 6);
        regModel(models, "STUDENT_ENROLLMENT", "Ghi danh học viên", "Quản lý đăng ký học và lịch học của học viên", PermissionCategory.TRAINING, 7);
        regModel(models, "SESSION_ATTENDANCE", "Điểm danh buổi học", "Điểm danh học viên, trợ giảng và đánh giá buổi học", PermissionCategory.TRAINING, 8);
        regModel(models, "LEAVE_REQUEST", "Đơn xin nghỉ phép", "Tạo, hủy và duyệt đơn xin nghỉ học", PermissionCategory.TRAINING, 9);
        regModel(models, "COACH_TIMESHEET", "Chấm công HLV", "Theo dõi chấm công của huấn luyện viên", PermissionCategory.TRAINING, 10);
        regModel(models, "CLASS_SCHEDULE", "Lịch lớp học (Nội bộ)", "Quyền lịch lớp cũ đã gộp vào khóa học", PermissionCategory.TRAINING, 11);

        // 2. PEOPLE
        regModel(models, "PERSON", "Hồ sơ cá nhân", "Quản lý thông tin học viên, phụ huynh, nhân sự", PermissionCategory.PEOPLE, 12);
        regModel(models, "POSITION", "Chức vụ / Cấp bậc", "Quản lý chức vụ và cấp bậc nghiệp vụ", PermissionCategory.PEOPLE, 13);
        regModel(models, "USER", "Tài khoản người dùng", "Quản lý tài khoản đăng nhập hệ thống", PermissionCategory.PEOPLE, 14);
        regModel(models, "USER_PERSON", "Liên kết Tài khoản - Hồ sơ", "Liên kết tài khoản với hồ sơ học viên/phụ huynh", PermissionCategory.PEOPLE, 15);

        // 3. TRAINING_ACTIVITY
        regModel(models, "BELT_EXAM", "Kỳ thi lên đai", "Quản lý kỳ thi thăng cấp đai", PermissionCategory.TRAINING_ACTIVITY, 16);
        regModel(models, "FITNESS", "Bài kiểm tra thể lực", "Quản lý danh mục chỉ số và bài kiểm tra thể lực", PermissionCategory.TRAINING_ACTIVITY, 17);
        regModel(models, "FITNESS_RECORD", "Kết quả thể lực", "Ghi nhận và theo dõi kết quả thể lực học viên", PermissionCategory.TRAINING_ACTIVITY, 18);
        regModel(models, "SPARRING", "Phòng đấu đối kháng", "Vận hành phòng đấu và phòng tập đối kháng", PermissionCategory.TRAINING_ACTIVITY, 19);

        // 4. FINANCE
        regModel(models, "WALLET", "Ví học viên", "Xem số dư ví và thực hiện hoàn tiền", PermissionCategory.FINANCE, 20);
        regModel(models, "WALLET_TRANSACTION", "Giao dịch ví", "Tra cứu lịch sử biến động số dư ví", PermissionCategory.FINANCE, 21);
        regModel(models, "WALLET_TOP_UP_REQUEST", "Yêu cầu nạp ví", "Tạo, nạp trực tiếp và duyệt yêu cầu nạp ví", PermissionCategory.FINANCE, 22);
        regModel(models, "COURSE_PURCHASE", "Mua gói khóa học", "Xem lịch sử mua gói và thực hiện mua gói học", PermissionCategory.FINANCE, 23);
        regModel(models, "ENROLLMENT_ADDON_PURCHASE", "Mua tiện ích ghi danh", "Xem lịch sử mua tiện ích bổ sung cho ghi danh", PermissionCategory.FINANCE, 24);

        // 5. COMMUNICATION
        regModel(models, "ANNOUNCEMENT", "Thông báo thủ công", "Soạn, gửi, thu hồi và nhắc đọc thông báo", PermissionCategory.COMMUNICATION, 25);
        regModel(models, "NOTIFICATION", "Cấu hình thông báo", "Xem và tùy chỉnh chính sách thông báo của trung tâm", PermissionCategory.COMMUNICATION, 26);
        regModel(models, "NOTIFICATION_RECIPIENT", "Người nhận thông báo (Nội bộ)", "Quản lý kỹ thuật bản ghi người nhận thông báo", PermissionCategory.COMMUNICATION, 27);

        // 6. MARKETING
        regModel(models, "LEAD", "Khách hàng tiềm năng (Lead)", "Quản lý danh sách khách hàng tư vấn tuyển sinh", PermissionCategory.MARKETING, 28);
        regModel(models, "TRIAL_REGISTRATION", "Đăng ký học thử", "Quản lý lịch hẹn và kết quả học thử", PermissionCategory.MARKETING, 29);
        regModel(models, "MARKETING_DASHBOARD", "Tổng quan Marketing", "Xem bảng điều khiển hiệu quả tuyển sinh", PermissionCategory.MARKETING, 30);
        regModel(models, "MARKETING_PERFORMANCE", "Hiệu suất Marketing", "Xem báo cáo hiệu suất theo đội ngũ và nhân sự", PermissionCategory.MARKETING, 31);
        regModel(models, "MARKETING_TEAM", "Nhóm Marketing", "Quản lý các nhóm phụ trách tuyển sinh", PermissionCategory.MARKETING, 32);
        regModel(models, "MARKETING_TEAM_MEMBER", "Thành viên nhóm Marketing", "Quản lý thành viên và trưởng nhóm Marketing", PermissionCategory.MARKETING, 33);
        regModel(models, "MARKETING_CONTENT", "Nội dung Marketing", "Quản lý bài viết, chiến dịch và cộng tác viên nội dung", PermissionCategory.MARKETING, 34);
        regModel(models, "MARKETING_CONTENT_SYNC", "Đồng bộ chỉ số nội dung", "Đồng bộ số liệu tương tác từ mạng xã hội", PermissionCategory.MARKETING, 35);
        regModel(models, "MARKETING_SOCIAL_ACCOUNT", "Tài khoản mạng xã hội", "Quản lý kết nối và token tài khoản mạng xã hội", PermissionCategory.MARKETING, 36);
        regModel(models, "MARKETING_REFERRAL", "Giới thiệu tuyển sinh", "Theo dõi liên kết và sự kiện giới thiệu học viên", PermissionCategory.MARKETING, 37);
        regModel(models, "MARKETING_TARGET", "Mục tiêu KPI Marketing", "Thiết lập và theo dõi chỉ tiêu tuyển sinh", PermissionCategory.MARKETING, 38);

        // 7. KNOWLEDGE
        regModel(models, "KNOWLEDGE", "Kho tri thức AI", "Quản lý tài liệu, FAQ và xuất bản tri thức cho AI", PermissionCategory.KNOWLEDGE, 39);

        // 8. ANALYTICS
        regModel(models, "ANALYTICS", "Phân tích & Thống kê", "Xem báo cáo biến động học viên và số liệu trung tâm", PermissionCategory.ANALYTICS, 40);

        // 9. ACCESS_CONTROL
        regModel(models, "ROLE", "Vai trò", "Tạo, sửa, xóa và xem danh sách vai trò", PermissionCategory.ACCESS_CONTROL, 41);
        regModel(models, "ROLE_PERMISSION", "Phân quyền vai trò", "Cấu hình quyền hạn chi tiết cho từng vai trò", PermissionCategory.ACCESS_CONTROL, 42);
        regModel(models, "USER_ROLE", "Gán vai trò người dùng", "Gán hoặc thu hồi vai trò của tài khoản", PermissionCategory.ACCESS_CONTROL, 43);
        regModel(models, "PERMISSION", "Danh mục quyền", "Xem danh mục quyền hệ thống", PermissionCategory.ACCESS_CONTROL, 44);

        // 10. SYSTEM
        regModel(models, "DEVICE", "Thiết bị điểm danh / IoT", "Quản lý thiết bị phần cứng tại cơ sở", PermissionCategory.SYSTEM, 45);
        regModel(models, "AUTH_SESSION", "Phiên đăng nhập (Nội bộ)", "Quản lý kỹ thuật phiên xác thực", PermissionCategory.SYSTEM, 46);
        regModel(models, "TENANT", "Quản trị Tenant (Nền tảng)", "Quản lý khởi tạo và cấu hình tenant toàn hệ thống", PermissionCategory.SYSTEM, 47);

        this.modelsByName = Collections.unmodifiableMap(models);

        Map<String, List<String>> customRequires = buildCustomRequires();
        Map<String, List<String>> customRecommended = buildCustomRecommended();
        Map<String, String[]> customLabels = buildCustomLabels();

        Map<String, PermissionMeta> perms = new LinkedHashMap<>();
        List<PermissionMeta> ordered = new ArrayList<>();
        int idx = 1;
        for (PermissionDefinition def : PermissionDefinition.values()) {
            String code = def.getCode();
            ModelMeta modelMeta = models.get(def.getModel());
            if (modelMeta == null) {
                throw new IllegalStateException("Missing ModelMeta for model: " + def.getModel());
            }

            PermissionClassification classification = PLATFORM_ONLY_CODES.contains(code)
                    ? PermissionClassification.PLATFORM_ONLY
                    : INTERNAL_CODES.contains(code)
                    ? PermissionClassification.INTERNAL
                    : PermissionClassification.BUSINESS;

            String[] ld = customLabels.get(code);
            String label = ld != null ? ld[0] : defaultLabel(def, modelMeta);
            String desc = ld != null ? ld[1] : defaultDescription(def, modelMeta);

            List<String> req = customRequires.containsKey(code)
                    ? customRequires.get(code)
                    : defaultRequires(def);
            List<String> rec = customRecommended.getOrDefault(code, List.of());

            PermissionMeta meta = new PermissionMeta(
                    def,
                    label,
                    desc,
                    classification,
                    idx++,
                    List.copyOf(req),
                    List.copyOf(rec)
            );
            perms.put(code, meta);
            ordered.add(meta);
        }
        this.permissionsByCode = Collections.unmodifiableMap(perms);
        this.orderedPermissions = Collections.unmodifiableList(ordered);
    }

    public Optional<PermissionMeta> findPermission(String code) {
        if (code == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(permissionsByCode.get(code.trim().toUpperCase(Locale.ROOT)));
    }

    public PermissionMeta getPermission(String code) {
        return findPermission(code).orElseThrow(() ->
                new IllegalArgumentException("Unknown permission code: " + code));
    }

    public ModelMeta getModel(String model) {
        ModelMeta meta = modelsByName.get(model);
        if (meta == null) {
            throw new IllegalArgumentException("Unknown permission model: " + model);
        }
        return meta;
    }

    public List<PermissionMeta> getAllPermissions() {
        return orderedPermissions;
    }

    public Map<String, ModelMeta> getAllModels() {
        return modelsByName;
    }

    public Map<String, PermissionMeta> getPermissionsByCode() {
        return permissionsByCode;
    }

    private static void regModel(
            Map<String, ModelMeta> map,
            String model,
            String label,
            String description,
            PermissionCategory category,
            int order
    ) {
        map.put(model, new ModelMeta(model, label, description, category, order));
    }

    private static List<String> defaultRequires(PermissionDefinition def) {
        if (def.getAction() == PermissionAction.READ) {
            return List.of();
        }
        String readCode = def.getModel() + "_READ";
        for (PermissionDefinition candidate : PermissionDefinition.values()) {
            if (candidate.getCode().equals(readCode)) {
                return List.of(readCode);
            }
        }
        return List.of();
    }

    private static String defaultLabel(PermissionDefinition def, ModelMeta modelMeta) {
        String actionVi = switch (def.getAction()) {
            case READ -> "Xem";
            case CREATE -> "Tạo mới";
            case UPDATE -> "Cập nhật";
            case DELETE -> "Xóa";
            case APPROVE -> "Phê duyệt";
        };
        return actionVi + " " + modelMeta.label().toLowerCase(Locale.ROOT);
    }

    private static String defaultDescription(PermissionDefinition def, ModelMeta modelMeta) {
        String actionVi = switch (def.getAction()) {
            case READ -> "Cho phép xem danh sách và chi tiết";
            case CREATE -> "Cho phép tạo mới dữ liệu";
            case UPDATE -> "Cho phép chỉnh sửa và cập nhật";
            case DELETE -> "Cho phép xóa dữ liệu";
            case APPROVE -> "Cho phép phê duyệt yêu cầu";
        };
        return actionVi + " " + modelMeta.label().toLowerCase(Locale.ROOT) + ".";
    }

    private static Map<String, List<String>> buildCustomRequires() {
        Map<String, List<String>> m = new LinkedHashMap<>();

        // Course & ClassSession & Attendance & StaffAssignment
        m.put("COURSE_CREATE", List.of("COURSE_READ", "BRANCH_READ"));
        m.put("COURSE_UPDATE", List.of("COURSE_READ", "BRANCH_READ"));
        m.put("COURSE_DELETE", List.of("COURSE_READ"));

        m.put("CLASS_SESSION_CREATE", List.of("CLASS_SESSION_READ", "COURSE_READ", "BRANCH_READ"));
        m.put("CLASS_SESSION_UPDATE", List.of("CLASS_SESSION_READ"));
        m.put("CLASS_SESSION_DELETE", List.of("CLASS_SESSION_READ"));

        m.put("SESSION_ATTENDANCE_CREATE", List.of("SESSION_ATTENDANCE_READ", "CLASS_SESSION_READ"));
        m.put("SESSION_ATTENDANCE_UPDATE", List.of("SESSION_ATTENDANCE_READ", "CLASS_SESSION_READ"));
        m.put("SESSION_ATTENDANCE_DELETE", List.of("SESSION_ATTENDANCE_READ", "CLASS_SESSION_READ"));

        m.put("COURSE_STAFF_ASSIGNMENT_CREATE", List.of("COURSE_STAFF_ASSIGNMENT_READ", "COURSE_READ", "PERSON_READ"));
        m.put("COURSE_STAFF_ASSIGNMENT_UPDATE", List.of("COURSE_STAFF_ASSIGNMENT_READ", "COURSE_READ", "PERSON_READ"));
        m.put("COURSE_STAFF_ASSIGNMENT_DELETE", List.of("COURSE_STAFF_ASSIGNMENT_READ", "COURSE_READ", "PERSON_READ"));

        // People & RBAC
        m.put("USER_PERSON_CREATE", List.of("USER_PERSON_READ", "USER_READ", "PERSON_READ"));
        m.put("USER_PERSON_UPDATE", List.of("USER_PERSON_READ", "USER_READ", "PERSON_READ"));
        m.put("USER_PERSON_DELETE", List.of("USER_PERSON_READ", "USER_READ", "PERSON_READ"));

        m.put("USER_ROLE_CREATE", List.of("USER_ROLE_READ", "USER_READ", "ROLE_READ"));
        m.put("USER_ROLE_UPDATE", List.of("USER_ROLE_READ", "USER_READ", "ROLE_READ"));
        m.put("USER_ROLE_DELETE", List.of("USER_ROLE_READ", "USER_READ", "ROLE_READ"));

        m.put("ROLE_PERMISSION_CREATE", List.of("ROLE_PERMISSION_READ", "ROLE_READ", "PERMISSION_READ"));
        m.put("ROLE_PERMISSION_UPDATE", List.of("ROLE_PERMISSION_READ", "ROLE_READ", "PERMISSION_READ"));
        m.put("ROLE_PERMISSION_DELETE", List.of("ROLE_PERMISSION_READ", "ROLE_READ", "PERMISSION_READ"));

        // Announcements (no ASSIGNED -> ALL/TENANT, no auto-grant URGENT)
        m.put("ANNOUNCEMENT_SEND_ASSIGNED", List.of("ANNOUNCEMENT_READ_ASSIGNED"));
        m.put("ANNOUNCEMENT_SEND_TENANT", List.of("ANNOUNCEMENT_READ_ALL"));
        m.put("ANNOUNCEMENT_SEND_URGENT", List.of());
        m.put("ANNOUNCEMENT_RETRY", List.of());
        m.put("ANNOUNCEMENT_REVOKE", List.of());
        m.put("ANNOUNCEMENT_REMIND", List.of());

        // Knowledge (do not auto-grant REVIEW/PUBLISH)
        m.put("KNOWLEDGE_WRITE", List.of("KNOWLEDGE_READ"));
        m.put("KNOWLEDGE_REVIEW", List.of());
        m.put("KNOWLEDGE_PUBLISH", List.of());

        // Finance / Wallet / CoursePurchase
        m.put("WALLET_TOP_UP_REVIEW", List.of("WALLET_TOP_UP_REQUEST_READ"));
        m.put("WALLET_TOP_UP_DIRECT_CREATE", List.of("WALLET_TOP_UP_REQUEST_READ", "WALLET_READ", "PERSON_READ"));
        m.put("WALLET_REFUND_CREATE", List.of("WALLET_READ", "WALLET_TRANSACTION_READ"));
        m.put("COURSE_PURCHASE_CREATE", List.of("COURSE_PURCHASE_READ", "TRAINING_PLAN_READ", "WALLET_READ"));

        // Marketing
        m.put("MARKETING_CONTENT_CREATE", List.of("MARKETING_CONTENT_READ", "MARKETING_SOCIAL_ACCOUNT_READ"));
        m.put("MARKETING_CONTENT_UPDATE", List.of("MARKETING_CONTENT_READ"));
        m.put("MARKETING_CONTENT_SYNC_UPDATE", List.of("MARKETING_CONTENT_READ"));
        m.put("MARKETING_TEAM_MEMBER_CREATE", List.of("MARKETING_TEAM_MEMBER_READ", "MARKETING_TEAM_READ", "USER_READ"));
        m.put("MARKETING_TEAM_MEMBER_UPDATE", List.of("MARKETING_TEAM_MEMBER_READ", "MARKETING_TEAM_READ", "USER_READ"));

        // Leave Request
        m.put("LEAVE_REQUEST_CREATE", List.of());
        m.put("LEAVE_REQUEST_UPDATE", List.of("LEAVE_REQUEST_READ"));
        m.put("LEAVE_REQUEST_REVIEW", List.of("LEAVE_REQUEST_READ"));

        // Sparring
        m.put("SPARRING_OPERATE", List.of());

        return m;
    }

    private static Map<String, List<String>> buildCustomRecommended() {
        Map<String, List<String>> m = new LinkedHashMap<>();
        m.put("LEAVE_REQUEST_CREATE", List.of("LEAVE_REQUEST_READ"));
        m.put("ANNOUNCEMENT_SEND_URGENT", List.of("ANNOUNCEMENT_SEND_ASSIGNED"));
        m.put("ANNOUNCEMENT_RETRY", List.of("ANNOUNCEMENT_READ_ASSIGNED"));
        m.put("ANNOUNCEMENT_REVOKE", List.of("ANNOUNCEMENT_READ_ASSIGNED"));
        m.put("ANNOUNCEMENT_REMIND", List.of("ANNOUNCEMENT_READ_ASSIGNED"));
        m.put("KNOWLEDGE_REVIEW", List.of("KNOWLEDGE_READ"));
        m.put("KNOWLEDGE_PUBLISH", List.of("KNOWLEDGE_READ"));
        return m;
    }

    private static Map<String, String[]> buildCustomLabels() {
        Map<String, String[]> m = new LinkedHashMap<>();
        // Custom high-clarity labels for non-standard action names & special business meanings
        m.put("ANNOUNCEMENT_SEND_ASSIGNED", new String[]{
                "Gửi thông báo (Lớp được phân công)",
                "Cho phép gửi thông báo đến học viên/phụ huynh thuộc các lớp được phân công."
        });
        m.put("ANNOUNCEMENT_SEND_TENANT", new String[]{
                "Gửi thông báo (Toàn trung tâm)",
                "Cho phép gửi thông báo tới mọi đối tượng trong toàn trung tâm, bao gồm nhân sự."
        });
        m.put("ANNOUNCEMENT_SEND_URGENT", new String[]{
                "Gửi thông báo khẩn cấp",
                "Cho phép đánh dấu thông báo ở mức độ khẩn cấp khi gửi."
        });
        m.put("ANNOUNCEMENT_READ_ALL", new String[]{
                "Xem tất cả thông báo đã gửi",
                "Cho phép xem lịch sử và chi tiết mọi thông báo trong trung tâm."
        });
        m.put("ANNOUNCEMENT_READ_ASSIGNED", new String[]{
                "Xem thông báo của tôi",
                "Cho phép xem lịch sử thông báo do chính mình tạo hoặc thuộc phạm vi được phân công."
        });
        m.put("ANNOUNCEMENT_RETRY", new String[]{
                "Gửi lại thông báo lỗi",
                "Cho phép thử gửi lại thông báo đẩy (push) bị thất bại."
        });
        m.put("ANNOUNCEMENT_REVOKE", new String[]{
                "Thu hồi thông báo",
                "Cho phép thu hồi thông báo đã phát hành."
        });
        m.put("ANNOUNCEMENT_REMIND", new String[]{
                "Nhắc đọc thông báo",
                "Cho phép gửi nhắc nhở tới những người nhận chưa đọc thông báo."
        });
        m.put("NOTIFICATION_READ", new String[]{
                "Xem chính sách thông báo",
                "Cho phép xem cấu hình chính sách thông báo tự động của trung tâm."
        });
        m.put("NOTIFICATION_UPDATE", new String[]{
                "Cập nhật chính sách thông báo",
                "Cho phép bật/tắt hoặc khôi phục cấu hình chính sách thông báo của trung tâm."
        });
        m.put("LEAVE_REQUEST_UPDATE", new String[]{
                "Hủy đơn xin nghỉ phép",
                "Cho phép hủy đơn xin nghỉ phép của học viên/bản thân khi đang chờ duyệt."
        });
        m.put("LEAVE_REQUEST_REVIEW", new String[]{
                "Duyệt đơn xin nghỉ phép",
                "Cho phép chấp thuận hoặc từ chối đơn xin nghỉ phép."
        });
        m.put("WALLET_TOP_UP_REQUEST_READ", new String[]{
                "Xem yêu cầu nạp ví",
                "Cho phép xem chi tiết, danh sách và ảnh chứng từ nạp ví."
        });
        m.put("WALLET_TOP_UP_REQUEST_CREATE", new String[]{
                "Tạo yêu cầu nạp ví",
                "Cho phép phụ huynh/học viên tạo yêu cầu nạp tiền vào ví và tải ảnh chứng từ."
        });
        m.put("WALLET_TOP_UP_REVIEW", new String[]{
                "Duyệt yêu cầu nạp ví",
                "Cho phép duyệt hoặc từ chối yêu cầu nạp ví và ghi nhận cộng tiền."
        });
        m.put("WALLET_TOP_UP_DIRECT_CREATE", new String[]{
                "Nạp tiền trực tiếp vào ví",
                "Cho phép nhân viên tài chính nạp tiền trực tiếp vào ví của học viên."
        });
        m.put("WALLET_REFUND_CREATE", new String[]{
                "Hoàn tiền vào ví",
                "Cho phép thực hiện giao dịch hoàn tiền vào ví học viên."
        });
        m.put("COURSE_PURCHASE_READ", new String[]{
                "Xem lịch sử mua gói học",
                "Cho phép xem lịch sử và chi tiết các giao dịch mua gói khóa học."
        });
        m.put("COURSE_PURCHASE_CREATE", new String[]{
                "Mua gói khóa học",
                "Cho phép đăng ký mua gói khóa học bằng số dư ví."
        });
        m.put("SPARRING_OPERATE", new String[]{
                "Điều hành phòng đấu đối kháng",
                "Cho phép tạo phòng, tải video và điều khiển chấm điểm đối kháng."
        });
        m.put("KNOWLEDGE_READ", new String[]{
                "Xem kho tri thức AI",
                "Cho phép xem danh sách, tìm kiếm và đọc chi tiết tài liệu tri thức."
        });
        m.put("KNOWLEDGE_WRITE", new String[]{
                "Biên tập kho tri thức AI",
                "Cho phép tạo, chỉnh sửa bản nháp và gửi duyệt tài liệu/FAQ."
        });
        m.put("KNOWLEDGE_REVIEW", new String[]{
                "Phê duyệt / Từ chối tri thức AI",
                "Cho phép kiểm duyệt và từ chối nội dung tri thức chờ duyệt."
        });
        m.put("KNOWLEDGE_PUBLISH", new String[]{
                "Xuất bản / Xóa tri thức AI",
                "Cho phép xuất bản chính thức hoặc xóa mục tri thức khỏi kho AI."
        });
        m.put("MARKETING_CONTENT_SYNC_UPDATE", new String[]{
                "Đồng bộ chỉ số nội dung Marketing",
                "Cho phép kích hoạt đồng bộ lượt xem/tương tác bài viết từ mạng xã hội."
        });
        m.put("ANALYTICS_READ", new String[]{
                "Xem báo cáo phân tích học viên",
                "Cho phép xem biểu đồ và thống kê biến động học viên."
        });
        m.put("CLASS_SESSION_DELETE", new String[]{
                "Hủy / Xóa buổi học",
                "Cho phép xóa buổi học khỏi lịch giảng dạy."
        });
        m.put("SESSION_ATTENDANCE_DELETE", new String[]{
                "Xóa / Bổ sung điểm danh buổi đã đóng",
                "Cho phép xóa bản ghi điểm danh và điểm danh bổ sung cho buổi học đã hoàn thành."
        });
        m.put("COURSE_STAFF_ASSIGNMENT_DELETE", new String[]{
                "Kết thúc / Xóa phân công nhân sự",
                "Cho phép kết thúc hoặc xóa phân công HLV/quản lý khỏi khóa học."
        });
        m.put("TENANT_READ", new String[]{
                "Xem thông tin Tenant (Nền tảng)",
                "Quyền nền tảng xem danh sách/chi tiết tenant."
        });
        m.put("TENANT_CREATE", new String[]{
                "Khởi tạo Tenant mới (Nền tảng)",
                "Quyền nền tảng khởi tạo trung tâm/tenant mới."
        });
        m.put("TENANT_UPDATE", new String[]{
                "Cập nhật cấu hình Tenant (Nền tảng)",
                "Quyền nền tảng cập nhật đường dẫn/cấu hình tenant."
        });
        return m;
    }
}
