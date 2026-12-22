package com.dat.ai_receptionist_web.service.Training;

import com.dat.ai_receptionist_web.domain.Catalog.Course;
import com.dat.ai_receptionist_web.cache.CacheDomain;
import com.dat.ai_receptionist_web.cache.CacheInvalidator;
import com.dat.ai_receptionist_web.domain.Core.Person;
import com.dat.ai_receptionist_web.domain.Training.ClassSession;
import com.dat.ai_receptionist_web.domain.Training.CourseStaffAssignment;
import com.dat.ai_receptionist_web.domain.Training.SessionAttendance;
import com.dat.ai_receptionist_web.domain.Training.StudentEnrollment;
import com.dat.ai_receptionist_web.domain.Training.command.AttendanceCommandType;
import com.dat.ai_receptionist_web.dto.Catalog.CourseDTO;
import com.dat.ai_receptionist_web.dto.PageResponse;
import com.dat.ai_receptionist_web.dto.Training.SessionAttendanceDTO;
import com.dat.ai_receptionist_web.dto.Training.SessionAttendanceFilter;
import com.dat.ai_receptionist_web.dto.Training.command.AttendanceCommandDTO;
import com.dat.ai_receptionist_web.dto.Training.command.SessionAttendanceCommandMessage;
import com.dat.ai_receptionist_web.enums.Security.PermissionDefinition;
import com.dat.ai_receptionist_web.enums.Training.AssignmentType;
import com.dat.ai_receptionist_web.enums.Training.AttendanceStatus;
import com.dat.ai_receptionist_web.enums.Training.EvaluationStatus;
import com.dat.ai_receptionist_web.error.ApiException;
import com.dat.ai_receptionist_web.error.code.CoreErrorCode;
import com.dat.ai_receptionist_web.error.code.GeneralErrorCode;
import com.dat.ai_receptionist_web.error.code.TrainingErrorCode;
import com.dat.ai_receptionist_web.mapper.Training.SessionAttendanceMapper;
import com.dat.ai_receptionist_web.repository.Core.PersonRepository;
import com.dat.ai_receptionist_web.repository.Training.ClassSessionRepository;
import com.dat.ai_receptionist_web.repository.Training.CourseStaffAssignmentRepository;
import com.dat.ai_receptionist_web.repository.Training.SessionAttendanceQueryRepository.AttendanceStatsRow;
import com.dat.ai_receptionist_web.repository.Training.SessionAttendanceRepository;
import com.dat.ai_receptionist_web.repository.Training.StudentEnrollmentRepository;
import com.dat.ai_receptionist_web.service.Core.PersonCodePolicy;
import com.dat.ai_receptionist_web.service.Notification.engine.NotificationEngine;
import com.dat.ai_receptionist_web.service.Notification.engine.command.AttendanceEvaluationUpdatedCommand;
import com.dat.ai_receptionist_web.service.Notification.engine.command.AttendanceRecordedCommand;
import com.dat.ai_receptionist_web.service.Security.access.AccessContext;
import com.dat.ai_receptionist_web.service.Security.access.CurrentAccessContextResolver;
import com.dat.ai_receptionist_web.service.Training.access.ClassSessionAccessPolicy;
import com.dat.ai_receptionist_web.service.Training.access.SessionAttendanceAccessPolicy;
import com.dat.ai_receptionist_web.service.Training.access.TrainingAccessScope;
import com.dat.ai_receptionist_web.service.Training.command.AttendanceCommandService;
import com.dat.ai_receptionist_web.specification.SessionAttendanceSpecification;
import com.dat.ai_receptionist_web.util.SecurityUtil;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Dịch vụ quản lý bản ghi điểm danh theo buổi tập.
 * Chịu trách nhiệm truy vấn, thống kê, tạo, cập nhật, đánh giá, xóa,
 * khởi tạo hàng loạt và xử lý check-in cho học viên hoặc nhân sự theo phân công.
 * Các thao tác nghiệp vụ kết hợp chính sách truy cập, lưu trữ dữ liệu,
 * thông báo và điều phối command qua hàng đợi.
 */
@Service
@RequiredArgsConstructor
public class SessionAttendanceService {
    /**
     * Sắp xếp mặc định: bản ghi tạo mới nhất trước; dùng ID giảm dần làm tiêu chí phụ khi thời điểm tạo trùng nhau.
     */
    private static final Sort DEFAULT_LIST_SORT = Sort.by(
            Sort.Order.desc("createdAt"),
            Sort.Order.desc("sessionAttendanceId")
    );
    /**
     * Danh sách trường sắp xếp được phép từ API và đường dẫn thuộc tính entity tương ứng.
     */
    private static final Map<String, String> ALLOWED_SORT_PROPERTIES = Map.of(
            "createdAt",
            "createdAt",
            "checkInTime",
            "checkInTime",
            "attendanceStatus",
            "attendanceStatus",
            "evaluationStatus",
            "evaluationStatus",
            "sessionDate",
            "classSession.sessionDate"
    );

    /**
     * Truy vấn và lưu trữ bản ghi điểm danh.
     */
    private final SessionAttendanceRepository repository;
    /**
     * Chuyển đổi entity, DTO và cập nhật dữ liệu theo yêu cầu.
     */
    private final SessionAttendanceMapper mapper;
    /**
     * Truy vấn thông tin buổi tập.
     */
    private final ClassSessionRepository classSessionRepository;
    /**
     * Truy vấn đăng ký học viên và dữ liệu liên quan tới điểm danh.
     */
    private final StudentEnrollmentRepository studentEnrollmentRepository;
    /**
     * Truy vấn thông tin cá nhân.
     */
    private final PersonRepository personRepository;
    /**
     * Truy vấn phân công nhân sự trong khóa học.
     */
    private final CourseStaffAssignmentRepository courseStaffAssignmentRepository;
    /**
     * Kiểm tra loại cá nhân theo quy tắc mã cá nhân.
     */
    private final PersonCodePolicy personCodePolicy;
    /**
     * Xác định ngữ cảnh truy cập hiện tại.
     */
    private final CurrentAccessContextResolver currentAccessContextResolver;
    /**
     * Kiểm tra phạm vi đọc và quyền thực hiện nghiệp vụ điểm danh.
     */
    private final SessionAttendanceAccessPolicy accessPolicy;
    /**
     * Kiểm tra quyền quản lý buổi tập theo phân công nhân sự.
     */
    private final ClassSessionAccessPolicy classSessionAccessPolicy;
    /**
     * Tiếp nhận command điểm danh để xử lý qua hàng đợi.
     */
    private final AttendanceCommandService attendanceCommandService;
    /**
     * Chuyển đổi payload command giữa đối tượng Java và JSON.
     */
    private final ObjectMapper objectMapper;
    /**
     * Gọi thông báo khi ghi nhận điểm danh hoặc cập nhật đánh giá.
     */
    private final NotificationEngine notificationEngine;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private CacheInvalidator cacheInvalidator;

    /**
     * Lấy danh sách bản ghi điểm danh theo bộ lọc, phân trang và phạm vi đọc của người dùng hiện tại.
     *
     * @param filter   Điều kiện lọc danh sách điểm danh.
     * @param pageable Thông tin phân trang và sắp xếp.
     * @return Trang dữ liệu điểm danh dạng rút gọn.
     */
    @Transactional(readOnly = true)
    public PageResponse<SessionAttendanceDTO.SimpleResponse> list(
            SessionAttendanceFilter filter,
            Pageable pageable
    ) {
        // Lấy ngữ cảnh truy cập và giới hạn phạm vi dữ liệu được phép đọc.
        AccessContext context = currentAccessContextResolver.current();
        TrainingAccessScope scope = accessPolicy.resolveReadScope(context);
        // Kết hợp bộ lọc nghiệp vụ và điều kiện phân quyền.
        Specification<SessionAttendance> specification =
                SessionAttendanceSpecification.matching(
                        filter,
                        context,
                        scope
                );
        // Chuẩn hóa tiêu chí sắp xếp trước khi truy vấn phân trang.
        Pageable effectivePageable = withDefaultSort(pageable);
        // Dùng cùng specification cho truy vấn dữ liệu và truy vấn đếm.
        Page<SessionAttendance> page = repository.findAll(
                specification,
                specification,
                effectivePageable
        );
        return PageResponse.of(
                page,
                mapper::toSimpleResponse
        );
    }

    /**
     * Lấy danh sách điểm danh kèm thống kê trên toàn bộ tập dữ liệu thỏa mãn cùng điều kiện lọc và phân quyền.
     *
     * @param filter   Điều kiện lọc dữ liệu.
     * @param pageable Thông tin phân trang và sắp xếp.
     * @return Thống kê tổng hợp và trang dữ liệu điểm danh.
     */
    @Transactional(readOnly = true)
    public SessionAttendanceDTO.AttendanceListResponse listWithStats(
            SessionAttendanceFilter filter,
            Pageable pageable
    ) {
        // Áp dụng phạm vi đọc giống luồng lấy danh sách thông thường.
        AccessContext context = currentAccessContextResolver.current();
        TrainingAccessScope scope = accessPolicy.resolveReadScope(context);
        Specification<SessionAttendance> specification =
                SessionAttendanceSpecification.matching(
                        filter,
                        context,
                        scope
                );
        // Truy vấn trang dữ liệu theo bộ lọc và thứ tự sắp xếp.
        Page<SessionAttendance> entityPage = repository.findAll(
                specification,
                specification,
                withDefaultSort(pageable)
        );
        PageResponse<SessionAttendanceDTO.SimpleResponse> page =
                PageResponse.of(
                        entityPage,
                        mapper::toSimpleResponse
                );
        // Thống kê dùng cùng bộ lọc, không chỉ giới hạn ở trang hiện tại.
        return new SessionAttendanceDTO.AttendanceListResponse(
                toStats(repository.summarize(specification)),
                page
        );
    }

    /**
     * Lấy chi tiết bản ghi điểm danh mà người dùng hiện tại có quyền đọc.
     *
     * @param id Mã định danh bản ghi điểm danh.
     * @return Chi tiết bản ghi và các thao tác được phép thực hiện.
     */
    @Transactional(readOnly = true)
    public SessionAttendanceDTO.Response get(UUID id) {
        AccessContext context = currentAccessContextResolver.current();
        SessionAttendance entity = findReadable(
                id,
                context
        );
        return mapper.toResponse(
                entity,
                allowedActions(
                        entity,
                        context
                )
        );
    }

    /**
     * Tạo bản ghi điểm danh và chuyển kết quả sang DTO rút gọn.
     *
     * @param request Thông tin yêu cầu tạo bản ghi.
     * @return Thông tin điểm danh vừa được tạo.
     */
    @Transactional
    public SessionAttendanceDTO.BriefResponse create(SessionAttendanceDTO.CreateRequest request) {
        return toBriefResponse(createAttendance(request).attendance());
    }

    /**
     * Xử lý nghiệp vụ tạo bản ghi điểm danh dùng chung: xác định người tham gia, kiểm tra tính hợp lệ và quyền tạo,
     * lưu dữ liệu và gọi dịch vụ thông báo.
     *
     * @param request Thông tin buổi tập, người tham gia và nội dung điểm danh.
     * @return Bản ghi đã lưu cùng ngữ cảnh truy cập đã sử dụng.
     */
    private CreatedAttendance createAttendance(SessionAttendanceDTO.CreateRequest request) {
        // Xác định ngữ cảnh và các đối tượng liên quan tới yêu cầu tạo.
        AccessContext context = currentAccessContextResolver.current();
        ClassSession session = classSessionRepository.findDetailedById(request.classSessionId())
                .orElseThrow(() -> new ApiException(TrainingErrorCode.CLASS_SESSION_NOT_FOUND));
        Person person = resolvePerson(request.personId());
        lockAttendanceParticipation(person.getPersonId(), session.getClassSessionId());
        StudentEnrollment enrollment = resolveEnrollment(
                request.studentEnrollmentId(),
                person,
                session,
                request.courseStaffAssignmentId(),
                request.attendanceStatus()
        );
        CourseStaffAssignment participantAssignment = resolveParticipantAssignment(request.courseStaffAssignmentId());

        // Không cho phép liên kết nhầm cá nhân hoặc đồng thời hai loại người tham gia.
        requireLinkedParticipationMatchesPerson(
                person,
                enrollment,
                participantAssignment
        );

        // Kiểm tra loại cá nhân học viên, kể cả trường hợp không có liên kết phân công.
        if (enrollment != null || participantAssignment == null) {
            personCodePolicy.requireStudent(person);
        }
        // Nếu có phân công nhân sự, xác thực cá nhân được phân công là nhân sự hệ thống.
        if (participantAssignment != null) {
            personCodePolicy.requireSystemEmployee(participantAssignment.getStaffPerson());
        }
        // Kiểm tra quyền quản lý buổi tập và điều kiện tạo điểm danh trước khi ghi dữ liệu.
        requireCanManageSession(context, session);
        accessPolicy.requireCanCreate(
                context,
                session,
                enrollment,
                participantAssignment,
                request.attendanceStatus()
        );

        // Khởi tạo bản ghi từ dữ liệu đã được xác định và kiểm tra.
        SessionAttendance entity = new SessionAttendance();
        entity.setClassSession(session);
        entity.setPerson(person);
        entity.setStudentEnrollment(enrollment);
        entity.setCourseStaffAssignment(participantAssignment);
        entity.setCheckInTime(request.checkInTime());
        entity.setAttendanceStatus(request.attendanceStatus());
        entity.setEvaluationStatus(request.evaluationStatus());
        entity.setNote(request.note());
        SessionAttendance saved = repository.save(entity);
        // Gọi dịch vụ thông báo sau khi lưu bản ghi.
        publishAttendanceRecorded(saved);
        bumpSessionDomain();
        return new CreatedAttendance(
                saved,
                context
        );
    }

    /**
     * Cập nhật bản ghi điểm danh sau khi kiểm tra quyền, sau đó gọi thông báo điểm danh và đánh giá.
     *
     * @param id      Mã bản ghi cần cập nhật.
     * @param request Dữ liệu cần cập nhật.
     * @return Chi tiết bản ghi sau cập nhật và các thao tác được phép.
     */
    @Transactional
    public SessionAttendanceDTO.Response update(
            UUID id,
            SessionAttendanceDTO.UpdateRequest request) {
        AccessContext context = currentAccessContextResolver.current();
        SessionAttendance entity = findManageable(id);
        requireCanManageSession(context, entity.getClassSession());
        // Kiểm tra quyền cập nhật đối với bản ghi cụ thể.
        accessPolicy.requireCanUpdate(entity);
        // Ánh xạ dữ liệu cập nhật vào entity hiện tại.
        mapper.updateEntity(
                request,
                entity
        );
        SessionAttendance saved = repository.save(entity);
        // Gọi cả hai loại thông báo sau khi lưu theo luồng cập nhật tổng quát.
        publishAttendanceRecorded(saved);
        publishEvaluationUpdated(saved);
        bumpSessionDomain();
        return mapper.toResponse(
                saved,
                allowedActions(
                        saved,
                        context
                )
        );
    }

    /**
     * Cập nhật nhiều bản ghi trong cùng giao dịch; chỉ gán các trường có giá trị khác null và phân nhóm thông báo
     * theo trường được cung cấp.
     *
     * @param request Danh sách bản ghi và các trường cần cập nhật.
     * @return Danh sách chi tiết các bản ghi đã lưu.
     */
    @Transactional
    public List<SessionAttendanceDTO.Response> updateBatch(SessionAttendanceDTO.BatchUpdateRequest request) {
        // Thu thập ID để truy vấn các bản ghi trong một lần.
        List<UUID> ids = request.records().stream()
                .map(SessionAttendanceDTO.BatchUpdateItem::sessionAttendanceId)
                .toList();
        List<SessionAttendance> entities = repository.findAllById(ids);
        // Từ chối nếu số bản ghi tìm thấy không khớp số ID yêu cầu.
        if (entities.size() != ids.size()) {
            throw new ApiException(TrainingErrorCode.SESSION_ATTENDANCE_NOT_FOUND);
        }
        // Lập bảng tra cứu theo ID để tránh tìm kiếm lặp trong danh sách.
        var byId = entities.stream().collect(Collectors.toMap(
                SessionAttendance::getSessionAttendanceId,
                item -> item
        ));
        AccessContext context = currentAccessContextResolver.current();
        Set<UUID> managedSessionIds = new HashSet<>();
        // Theo dõi riêng các bản ghi cần thông báo điểm danh và đánh giá.
        Set<UUID> attendanceChangedIds = new HashSet<>();
        Set<UUID> evaluationChangedIds = new HashSet<>();
        // Kiểm tra quyền và xử lý từng yêu cầu cập nhật.
        for (SessionAttendanceDTO.BatchUpdateItem item : request.records()) {
            SessionAttendance entity = byId.get(item.sessionAttendanceId());
            ClassSession session = entity.getClassSession();
            if (session == null || managedSessionIds.add(session.getClassSessionId())) {
                requireCanManageSession(context, session);
            }
            accessPolicy.requireCanUpdate(entity);
            // Chỉ cập nhật thời điểm đến khi yêu cầu cung cấp giá trị.
            if (item.checkInTime() != null) {
                entity.setCheckInTime(item.checkInTime());
            }
            // Gán trạng thái điểm danh và đánh dấu bản ghi để gọi thông báo.
            if (item.attendanceStatus() != null) {
                entity.setAttendanceStatus(item.attendanceStatus());
                attendanceChangedIds.add(entity.getSessionAttendanceId());
            }
            // Gán trạng thái đánh giá và đánh dấu bản ghi để gọi thông báo đánh giá.
            if (item.evaluationStatus() != null) {
                entity.setEvaluationStatus(item.evaluationStatus());
                evaluationChangedIds.add(entity.getSessionAttendanceId());
            }
            // Thay đổi ghi chú cũng thuộc nhóm thông báo đánh giá.
            if (item.note() != null) {
                entity.setNote(item.note());
                evaluationChangedIds.add(entity.getSessionAttendanceId());
            }
        }
        // Gọi thông báo cho các nhóm bản ghi đã được đánh dấu; việc lưu hàng loạt nằm phía sau.
        entities.stream()
                .filter(entity -> attendanceChangedIds.contains(entity.getSessionAttendanceId()))
                .forEach(this::publishAttendanceRecorded);
        entities.stream()
                .filter(entity -> evaluationChangedIds.contains(entity.getSessionAttendanceId()))
                .forEach(this::publishEvaluationUpdated);
        // Lưu toàn bộ entity và chuyển kết quả sang DTO theo quyền truy cập hiện tại.
        List<SessionAttendance> savedEntities = repository.saveAll(entities);
        bumpSessionDomain();
        return savedEntities.stream()
                .map(this::toResponseForCurrentAccess)
                .toList();
    }

    /**
     * Cập nhật trạng thái điểm danh và thời điểm đến; tự gán thời điểm hiện tại nếu chưa có thời điểm đến và trạng
     * thái mới không phải vắng mặt.
     *
     * @param id      Mã bản ghi điểm danh.
     * @param request Trạng thái mới và thời điểm đến (nếu có).
     * @return Chi tiết bản ghi đã cập nhật.
     */
    @Transactional
    public SessionAttendanceDTO.Response updateStatus(
            UUID id,
            SessionAttendanceDTO.UpdateStatusRequest request) {
        AccessContext context = currentAccessContextResolver.current();
        SessionAttendance entity = findManageable(id);
        requireCanManageSession(context, entity.getClassSession());
        accessPolicy.requireCanUpdate(entity);
        AttendanceStatus previousStatus = entity.getAttendanceStatus();
        entity.setAttendanceStatus(request.attendanceStatus());
        // Ưu tiên thời điểm đến do người gọi cung cấp.
        if (request.checkInTime() != null) {
            entity.setCheckInTime(request.checkInTime());
            // Nếu chưa có thời điểm đến và không phải ABSENT, tự sử dụng thời điểm hiện tại.
        } else if (entity.getCheckInTime() == null && request.attendanceStatus() != AttendanceStatus.ABSENT) {
            entity.setCheckInTime(LocalDateTime.now());
        }
        SessionAttendance saved = repository.save(entity);
        if (previousStatus != null && previousStatus != saved.getAttendanceStatus()) {
            notificationEngine.publish(
                    com.dat.ai_receptionist_web.service.Notification.engine.command.AttendanceRecordedCommand
                            .withVariant("CORRECTED", saved));
        } else {
            publishAttendanceRecorded(saved);
        }
        if (saved.getAttendanceStatus() == AttendanceStatus.ABSENT) {
            checkConsecutiveAbsence(saved);
        }
        bumpSessionDomain();
        return toResponseForCurrentAccess(saved);
    }

    /**
     * Cập nhật riêng kết quả đánh giá và ghi chú; lưu và flush trước khi trả về dữ liệu đánh giá.
     *
     * @param id      Mã bản ghi điểm danh.
     * @param request Kết quả đánh giá và ghi chú cần cập nhật.
     * @return Thông tin đánh giá sau cập nhật.
     */
    @Transactional
    public SessionAttendanceDTO.EvaluationUpdateResult updateEvaluation(
            UUID id,
            SessionAttendanceDTO.UpdateEvaluationRequest request
    ) {
        AccessContext context = currentAccessContextResolver.current();
        SessionAttendance entity = repository.findEvaluationUpdateById(id)
                .orElseThrow(() -> new ApiException(TrainingErrorCode.SESSION_ATTENDANCE_NOT_FOUND));
        requireCanManageSession(context, entity.getClassSession());
        // Áp dụng chính sách dành riêng cho cập nhật đánh giá.
        accessPolicy.requireCanUpdateEvaluation(entity);
        if (request.evaluationStatus() != null) {
            entity.setEvaluationStatus(request.evaluationStatus());
        }
        if (request.note() != null) {
            entity.setNote(request.note());
        }
        // Flush dữ liệu trước khi đọc các trường kết quả, bao gồm thời điểm cập nhật.
        SessionAttendance saved = repository.saveAndFlush(entity);
        bumpSessionDomain();
        // Lời gọi thông báo đánh giá đang bị vô hiệu hóa trong code hiện tại; giữ nguyên.
//        attendanceNotificationService.notifyEvaluationUpdated(saved);
        return new SessionAttendanceDTO.EvaluationUpdateResult(
                saved.getSessionAttendanceId(),
                saved.getClassSession().getClassSessionId(),
                saved.getEvaluationStatus(),
                saved.getNote(),
                saved.getUpdatedAt()
        );
    }

    /**
     * Xóa một bản ghi điểm danh sau khi kiểm tra quyền xóa.
     *
     * @param id Mã bản ghi cần xóa.
     */
    @Transactional
    public void delete(UUID id) {
        AccessContext context = currentAccessContextResolver.current();
        SessionAttendance entity = findManageable(id);
        requireCanManageSession(context, entity.getClassSession());
        accessPolicy.requireCanDelete(entity);
        repository.delete(entity);
        bumpSessionDomain();
    }

    /**
     * Khởi tạo bản ghi điểm danh còn thiếu cho các học viên có đăng ký đang hiệu lực tại ngày diễn ra buổi tập. Bản
     * ghi mới mặc định vắng mặt và chờ đánh giá.
     *
     * @param request Yêu cầu khởi tạo chứa mã buổi tập.
     * @return Danh sách bản ghi điểm danh của buổi tập sau khi khởi tạo.
     */
    @Transactional
    public List<SessionAttendanceDTO.Response> batchInit(SessionAttendanceDTO.BatchInitRequest request) {
        AccessContext context = currentAccessContextResolver.current();
        ClassSession session = classSessionRepository.findById(request.classSessionId())
                .orElseThrow(() -> new ApiException(TrainingErrorCode.CLASS_SESSION_NOT_FOUND));
        requireCanManageSession(context, session);
        // Lấy các đăng ký đang hiệu lực của khóa học tại ngày buổi tập.
        List<StudentEnrollment> enrollments = studentEnrollmentRepository.findActiveEnrollmentsForCourseOnDate(
                session.getCourse().getCourseId(),
                session.getSessionDate()
        );
        // Thu thập ID đăng ký đã có bản ghi để không khởi tạo lặp.
        Set<UUID> existingEnrollmentIds = repository.findByClassSession_ClassSessionId(session.getClassSessionId())
                .stream()
                .filter(item -> item.getStudentEnrollment() != null)
                .map(item -> item.getStudentEnrollment().getStudentEnrollmentId())
                .collect(Collectors.toSet());
        // Chỉ tạo bản ghi cho đăng ký chưa được điểm danh trong buổi tập.
        List<SessionAttendance> newAttendances = enrollments.stream()
                .filter(enrollment -> !existingEnrollmentIds.contains(enrollment.getStudentEnrollmentId()))
                .map(enrollment -> {
                    accessPolicy.requireCanCreate(
                            session,
                            enrollment,
                            null
                    );
                    SessionAttendance entity = new SessionAttendance();
                    entity.setClassSession(session);
                    entity.setPerson(enrollment.getStudentPerson());
                    entity.setStudentEnrollment(enrollment);
                    // Bản ghi khởi tạo mặc định vắng mặt, chưa đánh giá và mang ghi chú BATCH_INIT.
                    entity.setAttendanceStatus(AttendanceStatus.ABSENT);
                    entity.setEvaluationStatus(EvaluationStatus.PENDING);
                    entity.setNote("BATCH_INIT");
                    return entity;
                })
                .toList();
        // Chỉ thực hiện lưu khi có bản ghi mới.
        if (!newAttendances.isEmpty()) {
            repository.saveAll(newAttendances);
            bumpSessionDomain();
        }
        // Đọc lại toàn bộ bản ghi của buổi tập, gồm dữ liệu cũ và mới.
        return repository.findByClassSession_ClassSessionId(session.getClassSessionId())
                .stream()
                .map(this::toResponseForCurrentAccess)
                .toList();
    }

    /**
     * Xóa hàng loạt bản ghi điểm danh sau khi kiểm tra đủ dữ liệu và quyền xóa đối với từng bản ghi.
     *
     * @param request Danh sách mã bản ghi cần xóa.
     */
    @Transactional
    public void bulkDelete(SessionAttendanceDTO.BulkDeleteRequest request) {
        List<SessionAttendance> entities = repository.findAllById(request.sessionAttendanceIds());
        if (entities.size() != request.sessionAttendanceIds().size()) {
            throw new ApiException(TrainingErrorCode.SESSION_ATTENDANCE_NOT_FOUND);
        }
        // Kiểm tra quyền của toàn bộ bản ghi trước khi gọi xóa hàng loạt.
        AccessContext context = currentAccessContextResolver.current();
        Set<UUID> managedSessionIds = new HashSet<>();
        for (SessionAttendance entity : entities) {
            ClassSession session = entity.getClassSession();
            if (session == null || managedSessionIds.add(session.getClassSessionId())) {
                requireCanManageSession(context, session);
            }
            accessPolicy.requireCanDelete(entity);
        }
        repository.deleteAll(entities);
        bumpSessionDomain();
    }

    private void bumpSessionDomain() {
        if (cacheInvalidator != null) {
            cacheInvalidator.bumpCurrentTenantEpochAfterCommit(CacheDomain.SESSION, CacheDomain.ATTENDANCE);
        }
    }

    /**
     * Ghi nhận điểm danh thủ công, bổ sung giá trị mặc định nếu thiếu thời điểm đến hoặc trạng thái đánh giá.
     *
     * @param request Thông tin điểm danh thủ công.
     * @return Chi tiết bản ghi vừa tạo cùng các thao tác được phép.
     */
    @Transactional
    public SessionAttendanceDTO.Response createManual(SessionAttendanceDTO.ManualLogRequest request) {
        // Chuẩn hóa yêu cầu thủ công về DTO tạo chung; dùng thời điểm hiện tại và PENDING nếu thiếu giá trị.
        SessionAttendanceDTO.CreateRequest createRequest = new SessionAttendanceDTO.CreateRequest(
                request.classSessionId(),
                request.personId(),
                request.studentEnrollmentId(),
                request.courseStaffAssignmentId(),
                request.checkInTime() == null ? LocalDateTime.now() : request.checkInTime(),
                request.attendanceStatus(),
                request.evaluationStatus() == null ? EvaluationStatus.PENDING : request.evaluationStatus(),
                request.note()
        );
        // Tái sử dụng nghiệp vụ tạo và ngữ cảnh truy cập để xây dựng response.
        CreatedAttendance created = createAttendance(createRequest);
        return mapper.toResponse(
                created.attendance(),
                allowedActions(
                        created.attendance(),
                        created.context()
                )
        );
    }

    /**
     * Điểm danh nhanh theo đăng ký học viên hoặc phân công nhân sự; chỉ gọi thông báo khi lần kiểm tra ban đầu chưa
     * tìm thấy bản ghi.
     *
     * @param request Mã buổi tập và mã liên kết người tham gia.
     * @return Chi tiết bản ghi điểm danh được tìm thấy hoặc tạo mới.
     */
    @Transactional
    public SessionAttendanceDTO.Response quickCheckIn(SessionAttendanceDTO.QuickCheckInRequest request) {
        AccessContext context = currentAccessContextResolver.current();
        ClassSession session = classSessionRepository.findById(request.classSessionId())
                .orElseThrow(() -> new ApiException(TrainingErrorCode.CLASS_SESSION_NOT_FOUND));
        requireCanManageSession(context, session);
        // Ưu tiên nhánh học viên nếu có mã đăng ký học viên.
        if (request.studentEnrollmentId() != null) {
            // Kiểm tra bản ghi đã tồn tại trước khi gọi nghiệp vụ check-in.
            boolean alreadyCheckedIn = repository
                    .findByClassSession_ClassSessionIdAndStudentEnrollment_StudentEnrollmentId(
                            request.classSessionId(),
                            request.studentEnrollmentId()
                    )
                    .isPresent();
            SessionAttendance attendance = checkInResolvedStudent(
                    request.classSessionId(),
                    request.studentEnrollmentId(),
                    LocalDateTime.now()
            );
            // Chỉ gọi thông báo nếu lần kiểm tra ban đầu chưa tìm thấy bản ghi.
            if (!alreadyCheckedIn) {
                publishAttendanceRecorded(attendance);
            }
            return toResponseForCurrentAccess(attendance);
        }
        // Kiểm tra bản ghi đã tồn tại trước khi gọi nghiệp vụ check-in.
        boolean alreadyCheckedIn = repository
                .findByClassSession_ClassSessionIdAndCourseStaffAssignment_CourseStaffAssignmentId(
                        request.classSessionId(),
                        request.courseStaffAssignmentId()
                )
                .isPresent();
        // Nếu không có mã đăng ký học viên, xử lý theo phân công nhân sự.
        SessionAttendance attendance = checkInResolvedStaff(
                request.classSessionId(),
                request.courseStaffAssignmentId(),
                LocalDateTime.now()
        );
        // Chỉ gọi thông báo nếu lần kiểm tra ban đầu chưa tìm thấy bản ghi.
        if (!alreadyCheckedIn) {
            publishAttendanceRecorded(attendance);
        }
        return toResponseForCurrentAccess(attendance);
    }

    private void publishAttendanceRecorded(SessionAttendance attendance) {
        if (attendance.getPerson() != null && attendance.getPerson().getPersonId() != null) {
            String variant = switch (attendance.getAttendanceStatus()) {
                case PRESENT -> "PRESENT";
                case LATE -> "LATE";
                case MAKEUP -> "MAKEUP";
                case ABSENT -> "ABSENT";
                default -> "DEFAULT";
            };
            notificationEngine.publish(AttendanceRecordedCommand.withVariant(variant, attendance));
        }
    }

    private void publishEvaluationUpdated(SessionAttendance attendance) {
        if (attendance.getPerson() != null
                && attendance.getPerson().getPersonId() != null
                && attendance.getEvaluationStatus() == EvaluationStatus.WEAK) {
            notificationEngine.publish(AttendanceEvaluationUpdatedCommand.from(attendance));
        }
    }

    private void checkConsecutiveAbsence(SessionAttendance saved) {
        if (saved.getPerson() == null || saved.getPerson().getPersonId() == null) {
            return;
        }
        UUID personId = saved.getPerson().getPersonId();
        List<SessionAttendance> recent = repository.findAll(
                (root, query, cb) -> cb.equal(root.get("person").get("personId"), personId),
                org.springframework.data.domain.PageRequest.of(0, 10,
                        org.springframework.data.domain.Sort.by(
                                org.springframework.data.domain.Sort.Direction.DESC, "createdAt"))
        ).getContent();
        int streak = 0;
        for (SessionAttendance item : recent) {
            if (item.getAttendanceStatus() == AttendanceStatus.EXCUSED) {
                continue;
            }
            if (item.getAttendanceStatus() == AttendanceStatus.ABSENT) {
                streak++;
            } else {
                break;
            }
        }
        if (streak >= 3) {
            java.util.Map<String, Object> payload = new java.util.LinkedHashMap<>();
            payload.put("personId", personId);
            payload.put("classSessionId", saved.getClassSession().getClassSessionId());
            payload.put("sessionAttendanceId", saved.getSessionAttendanceId());
            if (saved.getStudentEnrollment() != null) {
                payload.put("studentEnrollmentId", saved.getStudentEnrollment().getStudentEnrollmentId());
            }
            notificationEngine.publish(new com.dat.ai_receptionist_web.service.Notification.engine.GenericNotificationCommand(
                    com.dat.ai_receptionist_web.service.Notification.engine.NotificationEventCode.STUDENT_CONSECUTIVE_ABSENCE,
                    null,
                    saved.getSessionAttendanceId().toString(),
                    "AT03:" + personId + ":" + saved.getSessionAttendanceId(),
                    com.dat.ai_receptionist_web.service.Notification.engine.NotificationRecipients.person(personId),
                    java.util.Map.of(
                            "studentName", saved.getPerson().getFullName(),
                            "absenceCount", streak),
                    payload,
                    null
            ));
        }
    }

    /**
     * Đóng gói yêu cầu thành command điểm danh có mã yêu cầu riêng, tenant hiện tại và payload JSON để đưa vào hàng
     * đợi.
     *
     * @param type    Loại command điểm danh.
     * @param payload Dữ liệu nghiệp vụ của command.
     * @return Biên nhận từ dịch vụ tiếp nhận command.
     */
    public AttendanceCommandDTO.Receipt enqueueCommand(
            AttendanceCommandType type,
            Object payload) {
        // Tạo mã yêu cầu riêng để định danh command.
        UUID requestId = UUID.randomUUID();
        // Tuần tự hóa nội dung trước khi đưa vào hàng đợi.
        String payloadJson = writeJson(payload);
        // Gắn tenant hiện tại và chuyển command sang dịch vụ tiếp nhận.
        return attendanceCommandService.enqueueSessionAttendance(
                new SessionAttendanceCommandMessage(
                        com.dat.ai_receptionist_web.context.TenantContext.requireTenantId(),
                        requestId,
                        type,
                        payloadJson
                )
        );
    }

    /**
     * Giải mã payload JSON và điều phối command đã được lấy từ hàng đợi tới phương thức nghiệp vụ tương ứng.
     *
     * @param type        Loại command cần thực thi.
     * @param payloadJson Nội dung command đã được tuần tự hóa.
     * @return Kết quả nghiệp vụ tương ứng hoặc null đối với thao tác xóa hàng loạt.
     */
    @Transactional
    public Object executeQueuedCommand(
            AttendanceCommandType type,
            String payloadJson) {
        // Phân loại command và giải mã payload theo DTO của từng nghiệp vụ.
        return switch (type) {
            case SESSION_ATTENDANCE_BATCH_UPDATE -> updateBatch(readJson(
                    payloadJson,
                    SessionAttendanceDTO.BatchUpdateRequest.class
            ));
            case SESSION_ATTENDANCE_STATUS_UPDATE -> {
                // Command cập nhật trạng thái chứa cả ID và DTO yêu cầu.
                IdPayload<SessionAttendanceDTO.UpdateStatusRequest> payload = readJson(
                        payloadJson,
                        new TypeReference<>() {
                        }
                );
                yield updateStatus(
                        payload.id(),
                        payload.request()
                );
            }
            case SESSION_ATTENDANCE_EVALUATION_UPDATE -> {
                // Command cập nhật đánh giá cũng cần ID và DTO yêu cầu.
                IdPayload<SessionAttendanceDTO.UpdateEvaluationRequest> payload = readJson(
                        payloadJson,
                        new TypeReference<>() {
                        }
                );
                yield updateEvaluation(
                        payload.id(),
                        payload.request()
                );
            }
            case SESSION_ATTENDANCE_MANUAL_CREATE -> createManual(readJson(
                    payloadJson,
                    SessionAttendanceDTO.ManualLogRequest.class
            ));
            case SESSION_ATTENDANCE_QUICK_CHECK_IN -> quickCheckIn(readJson(
                    payloadJson,
                    SessionAttendanceDTO.QuickCheckInRequest.class
            ));
            case SESSION_ATTENDANCE_BATCH_INIT -> batchInit(readJson(
                    payloadJson,
                    SessionAttendanceDTO.BatchInitRequest.class
            ));
            case SESSION_ATTENDANCE_BULK_DELETE -> {
                bulkDelete(readJson(
                        payloadJson,
                        SessionAttendanceDTO.BulkDeleteRequest.class
                ));
                // Thao tác xóa hàng loạt không có dữ liệu kết quả để trả về.
                yield null;
            }
            // Từ chối loại command không được xử lý trong service này.
            default -> throw new ApiException(TrainingErrorCode.FACE_CHECK_IN_UNSUPPORTED_CONTEXT);
        };
    }

    /**
     * Tìm bản ghi điểm danh theo buổi tập và đăng ký học viên; chỉ tạo mới nếu chưa tìm thấy.
     *
     * @param classSessionId      Mã buổi tập.
     * @param studentEnrollmentId Mã đăng ký học viên.
     * @param checkInTime         Thời điểm điểm danh.
     * @return Bản ghi hiện có hoặc bản ghi vừa tạo.
     */
    @Transactional
    public SessionAttendance checkInResolvedStudent(
            UUID classSessionId,
            UUID studentEnrollmentId,
            LocalDateTime checkInTime) {
        // Tái sử dụng bản ghi theo cặp buổi tập và đăng ký, nếu đã tồn tại.
        return repository.findByClassSession_ClassSessionIdAndStudentEnrollment_StudentEnrollmentId(
                        classSessionId,
                        studentEnrollmentId
                )
                .orElseGet(() -> createResolvedStudentAttendance(
                        classSessionId,
                        studentEnrollmentId,
                        checkInTime
                ));
    }

    /**
     * Tìm bản ghi điểm danh theo phạm vi đọc được cấp cho ngữ cảnh truy cập.
     *
     * @param id      Mã bản ghi điểm danh.
     * @param context Ngữ cảnh truy cập của người dùng.
     * @return Bản ghi nằm trong phạm vi được đọc.
     */
    private SessionAttendance findReadable(
            UUID id,
            AccessContext context) {
        TrainingAccessScope scope = accessPolicy.resolveReadScope(context);
        // Truy vấn theo người dùng, cá nhân đang hoạt động và các cờ phạm vi đọc.
        return repository.findAccessibleById(
                id,
                context.userId(),
                context.activePersonId(),
                scope.unrestricted(),
                scope.self(),
                scope.dependents(),
                scope.assignedCourses()
        ).orElseThrow(() -> new ApiException(TrainingErrorCode.SESSION_ATTENDANCE_NOT_FOUND));
    }

    /**
     * Tìm bản ghi theo mã để phục vụ thao tác quản lý. Phương thức gọi vẫn phải kiểm tra quyền cập nhật hoặc xóa
     * tương ứng.
     *
     * @param id Mã bản ghi điểm danh.
     * @return Bản ghi tìm thấy.
     */
    private SessionAttendance findManageable(UUID id) {
        return repository.findById(id)
                .orElseThrow(() -> new ApiException(TrainingErrorCode.SESSION_ATTENDANCE_NOT_FOUND));
    }

    /**
     * Xác định đăng ký học viên từ mã được cung cấp hoặc từ cá nhân, lịch khóa học và ngày buổi tập; xử lý riêng
     * trường hợp học bù và phân công nhân sự.
     *
     * @param studentEnrollmentId     Mã đăng ký học viên nếu được cung cấp.
     * @param person                  Cá nhân được điểm danh.
     * @param session                 Buổi tập cần điểm danh.
     * @param courseStaffAssignmentId Mã phân công nhân sự nếu có.
     * @param attendanceStatus        Trạng thái điểm danh yêu cầu.
     * @return Đăng ký học viên tương ứng hoặc null nếu không cần liên kết đăng ký.
     */
    private StudentEnrollment resolveEnrollment(
            UUID studentEnrollmentId,
            Person person,
            ClassSession session,
            UUID courseStaffAssignmentId,
            AttendanceStatus attendanceStatus
    ) {
        // Nếu không có cả hai loại liên kết, xử lý theo ngữ cảnh học viên.
        if (studentEnrollmentId == null && courseStaffAssignmentId == null) {
            // Học bù không bắt buộc tự tìm đăng ký trong nhánh này.
            if (attendanceStatus == AttendanceStatus.MAKEUP) {
                return null;
            }
            // Không có liên kết người tham gia: suy ra đăng ký học viên từ cá nhân và lịch buổi tập.
            // Điểm danh nhân sự phải cung cấp mã phân công và không gắn đăng ký học viên.
            // A request without either participant link is treated as a student
            // attendance and resolved from the person and the session schedule.
            // Staff attendance still supplies courseStaffAssignmentId and must
            // remain enrollment-free.
            // Tìm đăng ký theo dữ liệu đã xác định.
            return studentEnrollmentRepository
                    .findDetailedForAttendanceByPersonAndCourseSchedule(
                            person.getPersonId(),
                            session.getCourseSchedule().getCourseScheduleId(),
                            session.getSessionDate()
                    )
                    .orElseThrow(() -> new ApiException(TrainingErrorCode.STUDENT_ENROLLMENT_NOT_FOUND));
        }
        // Nếu chỉ có phân công nhân sự thì không gắn đăng ký học viên.
        if (studentEnrollmentId == null) return null;
        return studentEnrollmentRepository.findDetailedForAttendanceById(studentEnrollmentId)
                .orElseThrow(() -> new ApiException(TrainingErrorCode.STUDENT_ENROLLMENT_NOT_FOUND));
    }

    /**
     * Tìm phân công nhân sự nếu có; chỉ chấp nhận loại phân công trợ giảng (ASSISTANT_COACH).
     *
     * @param courseStaffAssignmentId Mã phân công nhân sự.
     * @return Phân công phù hợp hoặc null khi không cung cấp mã.
     */
    private CourseStaffAssignment resolveParticipantAssignment(UUID courseStaffAssignmentId) {
        // Không có mã phân công thì không cần liên kết nhân sự.
        if (courseStaffAssignmentId == null) {
            return null;
        }
        CourseStaffAssignment assignment =
                courseStaffAssignmentRepository.findDetailedForAttendanceById(courseStaffAssignmentId)
                .orElseThrow(() -> new ApiException(TrainingErrorCode.COURSE_STAFF_ASSIGNMENT_NOT_FOUND));
        // Chỉ loại phân công trợ giảng được chấp nhận trong luồng này.
        if (assignment.getAssignmentType() != AssignmentType.ASSISTANT_COACH) {
            throw new ApiException(TrainingErrorCode.COURSE_STAFF_ASSIGNMENT_NOT_EFFECTIVE);
        }
        return assignment;
    }

    /**
     * Tìm cá nhân theo mã định danh; báo lỗi nếu không tồn tại.
     *
     * @param personId Mã định danh cá nhân.
     * @return Cá nhân được tìm thấy.
     */
    private Person resolvePerson(UUID personId) {
        return personRepository.findById(personId)
                .orElseThrow(() -> new ApiException(CoreErrorCode.PERSON_NOT_FOUND));
    }

    /**
     * Kiểm tra chỉ có tối đa một loại liên kết tham gia và cá nhân của liên kết phải trùng với cá nhân được điểm danh.
     *
     * @param person                Cá nhân được yêu cầu điểm danh.
     * @param enrollment            Đăng ký học viên nếu có.
     * @param participantAssignment Phân công nhân sự nếu có.
     */
    private void requireLinkedParticipationMatchesPerson(
            Person person,
            StudentEnrollment enrollment,
            CourseStaffAssignment participantAssignment
    ) {
        // Một bản ghi không được đồng thời liên kết đăng ký học viên và phân công nhân sự.
        if (enrollment != null && participantAssignment != null) {
            throw new ApiException(TrainingErrorCode.SESSION_ATTENDANCE_PARTICIPANT_INVALID);
        }
        // Lấy cá nhân từ loại liên kết được cung cấp, nếu có.
        Person linkedPerson = enrollment != null
                ? enrollment.getStudentPerson()
                : participantAssignment == null ? null : participantAssignment.getStaffPerson();
        // Từ chối nếu cá nhân của liên kết khác người được điểm danh.
        if (linkedPerson != null && !linkedPerson.getPersonId().equals(person.getPersonId())) {
            throw new ApiException(TrainingErrorCode.SESSION_ATTENDANCE_PARTICIPANT_INVALID);
        }
    }

    /**
     * Tạo bản ghi điểm danh cho học viên đã xác định đăng ký và buổi tập; kiểm tra loại cá nhân và quyền tạo trước
     * khi lưu.
     *
     * @param classSessionId      Mã buổi tập.
     * @param studentEnrollmentId Mã đăng ký học viên.
     * @param checkInTime         Thời điểm điểm danh.
     * @return Bản ghi đã lưu hoặc bản ghi được truy vấn lại khi gặp xung đột dữ liệu.
     */
    private SessionAttendance createResolvedStudentAttendance(
            UUID classSessionId,
            UUID studentEnrollmentId,
            LocalDateTime checkInTime) {
        ClassSession session = classSessionRepository.findById(classSessionId)
                .orElseThrow(() -> new ApiException(TrainingErrorCode.CLASS_SESSION_NOT_FOUND));
        StudentEnrollment enrollment = studentEnrollmentRepository.findById(studentEnrollmentId)
                .orElseThrow(() -> new ApiException(TrainingErrorCode.STUDENT_ENROLLMENT_NOT_FOUND));
        lockAttendanceParticipation(enrollment.getStudentPerson().getPersonId(), classSessionId);
        var existing = repository.findByClassSession_ClassSessionIdAndStudentEnrollment_StudentEnrollmentId(
                classSessionId, studentEnrollmentId);
        if (existing.isPresent()) return existing.get();
        // Kiểm tra loại cá nhân học viên và chính sách tạo bản ghi.
        personCodePolicy.requireStudent(enrollment.getStudentPerson());
        accessPolicy.requireCanCreate(
                session,
                enrollment,
                null
        );
        // Khởi tạo dữ liệu check-in chung rồi gắn người học và đăng ký.
        SessionAttendance entity = baseResolvedAttendance(
                session,
                checkInTime
        );
        entity.setPerson(enrollment.getStudentPerson());
        entity.setStudentEnrollment(enrollment);
        // Cung cấp hàm truy vấn lại bản ghi theo khóa nghiệp vụ nếu lưu gặp lỗi toàn vẹn dữ liệu.
        return saveResolvedAttendance(
                entity,
                () -> repository
                        .findByClassSession_ClassSessionIdAndStudentEnrollment_StudentEnrollmentId(
                                classSessionId,
                                studentEnrollmentId
                        )
                        .orElseThrow(() -> new ApiException(TrainingErrorCode.SESSION_ATTENDANCE_NOT_FOUND))
        );
    }

    /**
     * Khởi tạo dữ liệu điểm danh dùng chung cho luồng check-in đã xác định người tham gia.
     *
     * @param session     Buổi tập được điểm danh.
     * @param checkInTime Thời điểm đến.
     * @return Entity điểm danh chưa được lưu, chưa gắn người tham gia.
     */
    private SessionAttendance baseResolvedAttendance(
            ClassSession session,
            java.time.LocalDateTime checkInTime) {
        SessionAttendance entity = new SessionAttendance();
        entity.setClassSession(session);
        entity.setCheckInTime(checkInTime);
        // So sánh giờ đến với giờ bắt đầu: đến sau là LATE, đến đúng giờ hoặc sớm hơn là PRESENT.
        entity.setAttendanceStatus(checkInTime.toLocalTime().isAfter(session.getStartTime())
                ? AttendanceStatus.LATE
                : AttendanceStatus.PRESENT);
        // Đánh giá mặc định đang chờ; ghi chú đánh dấu luồng FACE_CHECK_IN.
        entity.setEvaluationStatus(EvaluationStatus.PENDING);
        entity.setNote("FACE_CHECK_IN");
        return entity;
    }

    private void lockAttendanceParticipation(UUID personId, UUID sessionId) {
        personRepository.lockForParticipation(personId);
        classSessionRepository.lockParticipationSessions(List.of(sessionId));
    }

    /**
     * Thử lưu và flush bản ghi; nếu gặp lỗi toàn vẹn dữ liệu thì gọi hàm truy vấn bản ghi hiện có do bên gọi cung cấp.
     *
     * @param entity                Entity điểm danh cần lưu.
     * @param existingAfterConflict Hàm cung cấp bản ghi thay thế khi gặp lỗi toàn vẹn dữ liệu.
     * @return Bản ghi được lưu hoặc kết quả của hàm truy vấn thay thế.
     */
    private SessionAttendance saveResolvedAttendance(
            SessionAttendance entity,
            java.util.function.Supplier<SessionAttendance> existingAfterConflict
    ) {
        try {
            // Flush ngay để thử ghi dữ liệu và phát hiện lỗi toàn vẹn tại đây.
            SessionAttendance saved = repository.saveAndFlush(entity);
            bumpSessionDomain();
            return saved;
        } catch (DataIntegrityViolationException exception) {
            // Thử đọc lại bản ghi hiện có bằng hàm do bên gọi truyền vào.
            return existingAfterConflict.get();
        }
    }

    /**
     * Xác định các thao tác cập nhật và xóa được phép dựa trên quyền chức năng và chính sách truy cập đối với bản ghi.
     *
     * @param entity  Bản ghi cần xác định quyền thao tác.
     * @param context Ngữ cảnh truy cập hiện tại.
     * @return DTO mô tả các thao tác được phép.
     */
    private SessionAttendanceDTO.AllowedActions allowedActions(
            SessionAttendance entity,
            AccessContext context) {
        boolean canManage = canManageSession(context, entity.getClassSession());
        // Cần đồng thời có quyền quản lý buổi tập, quyền chức năng cập nhật và thỏa mãn chính sách cập nhật bản ghi.
        boolean update = canManage
                && context.hasPermission(PermissionDefinition.SESSION_ATTENDANCE_UPDATE.getCode())
                && canUpdate(entity);
        // Áp dụng điều kiện tương tự đối với thao tác xóa.
        boolean delete = canManage
                && context.hasPermission(PermissionDefinition.SESSION_ATTENDANCE_DELETE.getCode())
                && canDelete(entity);
        return mapper.toAllowedActions(
                update,
                delete
        );
    }

    private void requireCanManageSession(AccessContext context, ClassSession session) {
        if (session == null || session.getCourse() == null) {
            throw new ApiException(TrainingErrorCode.COURSE_STAFF_ASSIGNMENT_NOT_EFFECTIVE);
        }
        classSessionAccessPolicy.requireCanManage(
                context,
                session.getCourse().getCourseId(),
                session.getSessionDate()
        );
    }

    private boolean canManageSession(AccessContext context, ClassSession session) {
        if (session == null || session.getCourse() == null) {
            return false;
        }
        try {
            classSessionAccessPolicy.requireCanManage(
                    context,
                    session.getCourse().getCourseId(),
                    session.getSessionDate()
            );
            return true;
        } catch (ApiException ex) {
            return false;
        }
    }

    /**
     * Kiểm tra chính sách cập nhật, chuyển ApiException thành kết quả không được phép.
     *
     * @param entity Bản ghi cần kiểm tra.
     * @return true nếu chính sách cho phép cập nhật; ngược lại là false.
     */
    private boolean canUpdate(SessionAttendance entity) {
        try {
            accessPolicy.requireCanUpdate(entity);
            return true;
        } catch (ApiException ex) {
            return false;
        }
    }

    /**
     * Kiểm tra chính sách xóa, chuyển ApiException thành kết quả không được phép.
     *
     * @param entity Bản ghi cần kiểm tra.
     * @return true nếu chính sách cho phép xóa; ngược lại là false.
     */
    private boolean canDelete(SessionAttendance entity) {
        try {
            accessPolicy.requireCanDelete(entity);
            return true;
        } catch (ApiException ex) {
            return false;
        }
    }

    /**
     * Chuẩn hóa sắp xếp khi phân trang: giữ nguyên yêu cầu không phân trang, áp dụng sắp xếp mặc định nếu thiếu hoặc
     * ánh xạ trường sắp xếp theo danh sách cho phép.
     *
     * @param pageable Yêu cầu phân trang ban đầu.
     * @return Đối tượng phân trang có sắp xếp phù hợp.
     */
    private Pageable withDefaultSort(Pageable pageable) {
        // Giữ nguyên yêu cầu không phân trang.
        if (pageable.isUnpaged()) {
            return pageable;
        }
        // Dùng thứ tự mặc định nếu không có trường sắp xếp.
        if (pageable.getSort().isUnsorted()) {
            return PageRequest.of(
                    pageable.getPageNumber(),
                    pageable.getPageSize(),
                    DEFAULT_LIST_SORT
            );
        }
        Sort mappedSort = Sort.by(pageable.getSort().stream()
                .map(order -> {
                    // Ánh xạ tên trường từ API sang thuộc tính entity trong danh sách cho phép.
                    String mappedProperty = ALLOWED_SORT_PROPERTIES.get(order.getProperty());
                    // Từ chối tên trường không được hỗ trợ thay vì truyền trực tiếp vào truy vấn.
                    if (mappedProperty == null) {
                        throw new ApiException(
                                GeneralErrorCode.INVALID_REQUEST_PARAMETER,
                                "Unsupported sort property: " + order.getProperty()
                        );
                    }
                    // Giữ hướng sắp xếp của yêu cầu, chỉ thay đường dẫn thuộc tính.
                    return order.withProperty(mappedProperty);
                })
                .toList());
        return PageRequest.of(
                pageable.getPageNumber(),
                pageable.getPageSize(),
                mappedSort
        );
    }

    /**
     * Chuyển entity sang DTO chi tiết và tính quyền thao tác theo JWT hiện tại. Nếu không có JWT thì trả về DTO
     * không có quyền thao tác.
     *
     * @param entity Bản ghi cần chuyển đổi.
     * @return DTO chi tiết điểm danh.
     */
    private SessionAttendanceDTO.Response toResponseForCurrentAccess(SessionAttendance entity) {
        // Không tính quyền thao tác nếu không có JWT trong ngữ cảnh hiện tại.
        if (SecurityUtil.getJwt().isEmpty()) {
            return mapper.toResponse(
                    entity,
                    SessionAttendanceDTO.AllowedActions.none()
            );
        }
        AccessContext context = currentAccessContextResolver.current();
        return mapper.toResponse(
                entity,
                allowedActions(
                        entity,
                        context
                )
        );
    }

    /**
     * Tạo DTO điểm danh rút gọn, bao gồm thông tin buổi tập, khóa học, người tham gia và trạng thái điểm danh/đánh giá.
     *
     * @param entity Bản ghi cần chuyển đổi.
     * @return DTO rút gọn của bản ghi.
     */
    private SessionAttendanceDTO.BriefResponse toBriefResponse(SessionAttendance entity) {
        ClassSession session = entity.getClassSession();
        Course course = session.getCourse();
        StudentEnrollment enrollment = entity.getStudentEnrollment();
        CourseStaffAssignment assignment = entity.getCourseStaffAssignment();
        var participant = entity.getPerson();
        return new SessionAttendanceDTO.BriefResponse(
                entity.getSessionAttendanceId(),
                new SessionAttendanceDTO.ClassSessionBrief(
                        session.getClassSessionId(),
                        new CourseDTO.BriefResponse(
                                course.getCourseId(),
                                course.getName(),
                                null, 0, 0, null, null, null, null
                        ),
                        session.getSessionDate(),
                        session.getStartTime(),
                        session.getEndTime(),
                        session.getStatus()
                ),
                enrollment == null ? null : enrollment.getStudentEnrollmentId(),
                assignment == null ? null : assignment.getCourseStaffAssignmentId(),
                participant.getPersonId(),
                participant.getFullName(),
                entity.getCheckInTime(),
                entity.getAttendanceStatus(),
                entity.getEvaluationStatus(),
                entity.getNote(),
                entity.getCreatedAt()
        );
    }

    /**
     * Kết quả nội bộ của thao tác tạo điểm danh, giữ lại bản ghi đã lưu và ngữ cảnh truy cập.
     *
     * @param attendance Bản ghi điểm danh đã lưu.
     * @param context    Ngữ cảnh đã dùng để kiểm tra quyền tạo.
     */
    private record CreatedAttendance(
            SessionAttendance attendance,
            AccessContext context
    ) {
    }

    /**
     * Tìm bản ghi điểm danh theo buổi tập và phân công nhân sự; tạo mới nếu chưa có.
     *
     * @param classSessionId          Mã buổi tập.
     * @param courseStaffAssignmentId Mã phân công nhân sự.
     * @param checkInTime             Thời điểm điểm danh.
     * @return Bản ghi hiện có hoặc vừa tạo.
     */
    private SessionAttendance checkInResolvedStaff(
            UUID classSessionId,
            UUID courseStaffAssignmentId,
            LocalDateTime checkInTime) {
        // Tái sử dụng bản ghi theo cặp buổi tập và phân công nhân sự nếu đã có.
        return repository.findByClassSession_ClassSessionIdAndCourseStaffAssignment_CourseStaffAssignmentId(
                        classSessionId,
                        courseStaffAssignmentId
                )
                .orElseGet(() -> createResolvedStaffAttendance(
                        classSessionId,
                        courseStaffAssignmentId,
                        checkInTime
                ));
    }

    /**
     * Tạo bản ghi điểm danh cho nhân sự theo phân công đã xác định, sau khi kiểm tra phân công và quyền tạo.
     *
     * @param classSessionId          Mã buổi tập.
     * @param courseStaffAssignmentId Mã phân công nhân sự.
     * @param checkInTime             Thời điểm điểm danh.
     * @return Bản ghi đã lưu hoặc bản ghi truy vấn lại khi gặp xung đột dữ liệu.
     */
    private SessionAttendance createResolvedStaffAttendance(
            UUID classSessionId,
            UUID courseStaffAssignmentId,
            LocalDateTime checkInTime) {
        ClassSession session = classSessionRepository.findById(classSessionId)
                .orElseThrow(() -> new ApiException(TrainingErrorCode.CLASS_SESSION_NOT_FOUND));
        // Xác định phân công trợ giảng và kiểm tra chính sách tạo điểm danh.
        CourseStaffAssignment assignment = resolveParticipantAssignment(courseStaffAssignmentId);
        accessPolicy.requireCanCreate(
                session,
                null,
                assignment
        );
        // Khởi tạo bản ghi chung và gắn cá nhân nhân sự với phân công.
        SessionAttendance entity = baseResolvedAttendance(
                session,
                checkInTime
        );
        entity.setPerson(assignment.getStaffPerson());
        entity.setCourseStaffAssignment(assignment);
        // Thử lưu; cung cấp hàm đọc lại theo cặp buổi tập và phân công nếu xảy ra lỗi toàn vẹn.
        return saveResolvedAttendance(
                entity,
                () -> repository
                        .findByClassSession_ClassSessionIdAndCourseStaffAssignment_CourseStaffAssignmentId(
                                classSessionId,
                                courseStaffAssignmentId
                        )
                        .orElseThrow(() -> new ApiException(TrainingErrorCode.SESSION_ATTENDANCE_NOT_FOUND))
        );
    }

    /**
     * Chuyển dữ liệu thống kê từ repository sang DTO và tính tỷ lệ tham gia theo tổng số bản ghi.
     *
     * @param row Dòng dữ liệu thống kê tổng hợp.
     * @return DTO chứa số lượng theo trạng thái và tỷ lệ tham gia tính theo phần trăm.
     */
    private SessionAttendanceDTO.AttendanceStats toStats(AttendanceStatsRow row) {
        // Tỷ lệ tham gia = (có mặt + học bù + đi muộn) / tổng số bản ghi × 100; tránh chia cho 0.
        double rate = row.total() == 0
                ? 0.0
                : ((double) (row.present() + row.makeup() + row.late()) / row.total()) * 100.0;
        return new SessionAttendanceDTO.AttendanceStats(
                row.total(),
                rate,
                row.present(),
                row.absent(),
                row.excused(),
                row.makeup(),
                row.late(),
                row.evaluationGood(),
                row.evaluationAverage(),
                row.evaluationWeak(),
                row.evaluationPending()
        );
    }

    /**
     * Tuần tự hóa dữ liệu command thành chuỗi JSON.
     *
     * @param payload Đối tượng cần chuyển sang JSON.
     * @return Chuỗi JSON của payload.
     */
    private String writeJson(Object payload) {
        try {
            return objectMapper.writeValueAsString(payload);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException(
                    "Unable to serialize session attendance command",
                    exception
            );
        }
    }

    /**
     * Giải tuần tự hóa JSON thành đối tượng Java theo kiểu đích được cung cấp.
     *
     * @param <T>         Kiểu dữ liệu kết quả.
     * @param payloadJson Chuỗi JSON cần giải mã.
     * @param type        Thông tin kiểu đích (Class hoặc TypeReference hỗ trợ kiểu generic).
     * @return Đối tượng Java sau khi giải mã.
     */
    private <T> T readJson(
            String payloadJson,
            Class<T> type) {
        try {
            return objectMapper.readValue(
                    payloadJson,
                    type
            );
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException(
                    "Unable to deserialize session attendance command",
                    exception
            );
        }
    }

    /**
     * Giải tuần tự hóa JSON thành đối tượng Java theo kiểu đích được cung cấp.
     *
     * @param <T>         Kiểu dữ liệu kết quả.
     * @param payloadJson Chuỗi JSON cần giải mã.
     * @param type        Thông tin kiểu đích (Class hoặc TypeReference hỗ trợ kiểu generic).
     * @return Đối tượng Java sau khi giải mã.
     */
    private <T> T readJson(
            String payloadJson,
            TypeReference<T> type) {
        try {
            return objectMapper.readValue(
                    payloadJson,
                    type
            );
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException(
                    "Unable to deserialize session attendance command",
                    exception
            );
        }
    }

    /**
     * Cấu trúc payload dùng cho command cần ID bản ghi và DTO yêu cầu.
     *
     * @param <T>     Kiểu dữ liệu yêu cầu nghiệp vụ.
     * @param id      Mã bản ghi cần xử lý.
     * @param request Nội dung yêu cầu.
     */
    public record IdPayload<T>(
            UUID id,
            T request
    ) {
    }
}
