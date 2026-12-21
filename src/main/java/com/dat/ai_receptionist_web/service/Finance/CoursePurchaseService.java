package com.dat.ai_receptionist_web.service.Finance;

import com.dat.ai_receptionist_web.cache.CacheDomain;
import com.dat.ai_receptionist_web.cache.CacheInvalidator;
import com.dat.ai_receptionist_web.domain.Finance.CoursePurchase;
import com.dat.ai_receptionist_web.dto.Finance.CoursePurchaseDTO;
import com.dat.ai_receptionist_web.dto.PageResponse;
import com.dat.ai_receptionist_web.error.ApiException;
import com.dat.ai_receptionist_web.error.code.CoreErrorCode;
import com.dat.ai_receptionist_web.error.code.FinanceErrorCode;
import com.dat.ai_receptionist_web.mapper.Finance.CoursePurchaseMapper;
import com.dat.ai_receptionist_web.repository.Finance.CoursePurchaseRepository;
import com.dat.ai_receptionist_web.repository.Core.PersonRepository;
import com.dat.ai_receptionist_web.repository.Catalog.TrainingPlanRepository;
import com.dat.ai_receptionist_web.repository.Finance.WalletTransactionRepository;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class CoursePurchaseService {
    private final WalletAccessPolicy accessPolicy;
    private final com.dat.ai_receptionist_web.service.Security.access.CurrentAccessContextResolver accessContextResolver;
    private final CoursePurchaseRepository repository;
    private final CoursePurchaseMapper mapper;
    private final PersonRepository personRepository;
    private final TrainingPlanRepository trainingPlanRepository;
    private final WalletTransactionRepository walletTransactionRepository;

    @Autowired(required = false)
    private CacheInvalidator cacheInvalidator;

    @Transactional(readOnly = true)
    public java.util.List<CoursePurchaseDTO.CoursePurchaseHistoryGroupResponse> historyByPerson(UUID personId) {
        accessPolicy.requireCanReadPersonWallet(accessContextResolver.current(), personId);
        var rows = repository.findHistoryByPersonId(personId,
                com.dat.ai_receptionist_web.context.TenantContext.requireTenantId());
        var courses = new java.util.LinkedHashMap<UUID, com.dat.ai_receptionist_web.dto.Catalog.CourseDTO.BriefResponse>();
        var purchases = new java.util.LinkedHashMap<UUID, java.util.LinkedHashMap<UUID, CoursePurchaseDTO.BriefResponse>>();
        for (var row : rows) {
            courses.computeIfAbsent(row.getCourseId(), ignored -> mapper.toCourseBrief(row));
            purchases.computeIfAbsent(row.getCourseId(), ignored -> new java.util.LinkedHashMap<>())
                    .computeIfAbsent(row.getCoursePurchaseId(), ignored -> mapper.toBriefResponse(row));
        }
        return courses.entrySet().stream()
                .map(entry -> new CoursePurchaseDTO.CoursePurchaseHistoryGroupResponse(entry.getValue(),
                        java.util.List.copyOf(purchases.get(entry.getKey()).values())))
                .toList();
    }

    /**
     * Tác dụng: Lấy danh sách bản ghi theo điều kiện phân trang.
     * Input: Nhận Pageable pageable từ caller hoặc request.
     * Output: Trả về PageResponse<CoursePurchaseDTO.SimpleResponse> theo kết quả xử lý.
     */
    @Transactional(readOnly = true)
    public PageResponse<CoursePurchaseDTO.SimpleResponse> list(Pageable pageable) {
        accessPolicy.requireFinanceStaff(accessContextResolver.current());
        return PageResponse.of(repository.findAllDetailed(pageable), mapper::toSimpleResponse);
    }

    /**
     * Tác dụng: Lấy chi tiết một bản ghi theo khóa định danh.
     * Input: Nhận UUID id từ caller hoặc request.
     * Output: Trả về CoursePurchaseDTO.Response theo kết quả xử lý.
     */
    @Transactional(readOnly = true)
    public CoursePurchaseDTO.Response get(UUID id) {
        var entity = find(id);
        UUID studentPersonId = entity.getStudentPerson() != null ? entity.getStudentPerson().getPersonId() : null;
        accessPolicy.requireCanReadPersonWallet(accessContextResolver.current(), studentPersonId);
        return mapper.toResponse(entity);
    }

    /**
     * Tác dụng: Tạo mới bản ghi và trả về dữ liệu sau khi tạo.
     * Input: Nhận CoursePurchaseDTO.CreateRequest request từ caller hoặc request.
     * Output: Trả về CoursePurchaseDTO.Response theo kết quả xử lý.
     */
    @Transactional
    public CoursePurchaseDTO.Response create(CoursePurchaseDTO.CreateRequest request) {
        accessPolicy.requireFinanceStaff(accessContextResolver.current());
        CoursePurchase entity = new CoursePurchase();
        entity.setStudentPerson(personRepository.findById(request.studentPersonId()).orElseThrow(() -> new ApiException(CoreErrorCode.PERSON_NOT_FOUND)));
        entity.setTrainingPlan(trainingPlanRepository.findById(request.trainingPlanId()).orElseThrow(() -> new ApiException(com.dat.ai_receptionist_web.error.code.CatalogErrorCode.TRAINING_PLAN_NOT_FOUND)));
        entity.setDebitTransaction(walletTransactionRepository.findById(request.debitTransactionId()).orElseThrow(() -> new ApiException(FinanceErrorCode.WALLET_TRANSACTION_NOT_FOUND)));
        CoursePurchase saved = repository.save(entity);
        bumpEnrollmentSessionPlan();
        return mapper.toResponse(saved);
    }

    /**
     * Tác dụng: Cập nhật bản ghi hiện có và trả về dữ liệu sau khi cập nhật.
     * Input: Nhận UUID id, CoursePurchaseDTO.UpdateRequest request từ caller hoặc request.
     * Output: Trả về CoursePurchaseDTO.Response theo kết quả xử lý.
     */
    @Transactional
    public CoursePurchaseDTO.Response update(UUID id, CoursePurchaseDTO.UpdateRequest request) {
        accessPolicy.requireFinanceStaff(accessContextResolver.current());
        var entity = find(id);
        entity.setStudentPerson(personRepository.findById(request.studentPersonId()).orElseThrow(() -> new ApiException(CoreErrorCode.PERSON_NOT_FOUND)));
        entity.setTrainingPlan(trainingPlanRepository.findById(request.trainingPlanId()).orElseThrow(() -> new ApiException(com.dat.ai_receptionist_web.error.code.CatalogErrorCode.TRAINING_PLAN_NOT_FOUND)));
        entity.setDebitTransaction(walletTransactionRepository.findById(request.debitTransactionId()).orElseThrow(() -> new ApiException(FinanceErrorCode.WALLET_TRANSACTION_NOT_FOUND)));
        mapper.updateEntity(request, entity);
        CoursePurchase saved = repository.save(entity);
        bumpEnrollmentSessionPlan();
        return mapper.toResponse(saved);
    }

    /**
     * Tác dụng: Xóa hoặc vô hiệu hóa bản ghi theo định danh đầu vào.
     * Input: Nhận UUID id từ caller hoặc request.
     * Output: Không trả về dữ liệu; cập nhật trạng thái hoặc ném lỗi khi xử lý thất bại.
     */
    @Transactional
    public void delete(UUID id) {
        accessPolicy.requireFinanceStaff(accessContextResolver.current());
        var entity = find(id);
        repository.delete(entity);
        bumpEnrollmentSessionPlan();
    }

    private void bumpEnrollmentSessionPlan() {
        if (cacheInvalidator != null) {
            cacheInvalidator.bumpCurrentTenantEpochAfterCommit(
                    CacheDomain.ENROLLMENT,
                    CacheDomain.SESSION,
                    CacheDomain.PLAN
            );
        }
    }

    /**
     * Tác dụng: Tìm và trả về dữ liệu nội bộ theo điều kiện đầu vào.
     * Input: Nhận UUID id từ caller hoặc request.
     * Output: Trả về CoursePurchase theo kết quả xử lý.
     */
    private CoursePurchase find(UUID id) {
        return repository.findById(id).orElseThrow(() -> new ApiException(FinanceErrorCode.COURSE_PURCHASE_NOT_FOUND));
    }
}


