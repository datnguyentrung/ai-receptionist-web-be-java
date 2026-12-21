package com.dat.ai_receptionist_web.service.Core;

import com.dat.ai_receptionist_web.cache.CacheDomain;
import com.dat.ai_receptionist_web.cache.CacheInvalidator;
import com.dat.ai_receptionist_web.context.TenantContext;
import com.dat.ai_receptionist_web.domain.Core.Branch;
import com.dat.ai_receptionist_web.dto.Catalog.CourseScheduleDTO;
import com.dat.ai_receptionist_web.dto.Core.BranchDTO;
import com.dat.ai_receptionist_web.dto.PageResponse;
import com.dat.ai_receptionist_web.enums.Core.BranchStatus;
import com.dat.ai_receptionist_web.error.ApiException;
import com.dat.ai_receptionist_web.error.code.CoreErrorCode;
import com.dat.ai_receptionist_web.mapper.Core.BranchMapper;
import com.dat.ai_receptionist_web.repository.Catalog.CourseScheduleRepository;
import com.dat.ai_receptionist_web.repository.Core.BranchRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@Slf4j
@RequiredArgsConstructor
public class BranchService{
    private final BranchRepository branchRepository;

    private final BranchMapper branchMapper;

    private final CourseScheduleRepository courseScheduleRepository;

    @Autowired(required = false)
    private CacheInvalidator cacheInvalidator;

    /**
     * Tác dụng: Lấy danh sách bản ghi theo điều kiện phân trang.
     * Input: Nhận Pageable pageable từ caller hoặc request.
     * Output: Trả về PageResponse<BranchDTO.SimpleResponse> theo kết quả xử lý.
     */
    @Transactional(readOnly = true)
    @Cacheable(
            value = "branchList",
            condition = "@cacheFeatureFlags.isEnabled('reference') && (#pageable == null || #pageable.isUnpaged() || #pageable.pageNumber <= 5)",
            key = "@cacheEpoch.compositeEpoch(T(com.dat.ai_receptionist_web.cache.CacheDomain).BRANCH) + ':' + T(com.dat.ai_receptionist_web.util.CacheKeys).pageable(#pageable)",
            cacheManager = "redisCacheManager")
    public PageResponse<BranchDTO.SimpleResponse> list(Pageable pageable) {
        return PageResponse.of(
                branchRepository.findAllByTenantId(TenantContext.requireTenantId(), pageable),
                branchMapper::toSimpleResponse);
    }

    /**
     * Tác dụng: Lấy chi tiết một bản ghi theo khóa định danh.
     * Input: Nhận Long id từ caller hoặc request.
     * Output: Trả về BranchDTO.Response theo kết quả xử lý.
     */
    @Transactional(readOnly = true)
    @Cacheable(
            value = "branchDetail",
            condition = "@cacheFeatureFlags.isEnabled('reference')",
            key = "@cacheEpoch.compositeEpoch(T(com.dat.ai_receptionist_web.cache.CacheDomain).BRANCH, T(com.dat.ai_receptionist_web.cache.CacheDomain).SCHEDULE) + ':' + T(com.dat.ai_receptionist_web.util.CacheKeys).detailKey(T(com.dat.ai_receptionist_web.context.TenantContext).requireTenantId(), T(com.dat.ai_receptionist_web.cache.CacheDomain).BRANCH, #id)",
            cacheManager = "redisCacheManager")
    public BranchDTO.Response get(Long id) {
        Branch branch = find(id);
        List<CourseScheduleDTO.ScheduleByBranch> courseSchedules = courseScheduleRepository.findSchedulesByBranchId(id);
        return branchMapper.toResponse(branch, courseSchedules);
    }

    /**
     * Tác dụng: Tạo mới bản ghi và trả về dữ liệu sau khi tạo.
     * Input: Nhận BranchDTO.CreateRequest request từ caller hoặc request.
     * Output: Trả về BranchDTO.Response theo kết quả xử lý.
     */
    @Transactional
    public BranchDTO.Response create(BranchDTO.CreateRequest request) {
        Branch branch = branchMapper.toEntity(request);
        Branch saved = branchRepository.save(branch);
        bumpBranchDomains();
        return branchMapper.toResponse(saved);
    }

    /**
     * Tác dụng: Cập nhật bản ghi hiện có và trả về dữ liệu sau khi cập nhật.
     * Input: Nhận Long id, BranchDTO.UpdateRequest request từ caller hoặc request.
     * Output: Trả về BranchDTO.Response theo kết quả xử lý.
     */
    @Transactional
    public BranchDTO.Response update(Long id, BranchDTO.UpdateRequest request) {
        Branch branch = find(id);
        branchMapper.updateEntity(request, branch);
        Branch saved = branchRepository.save(branch);
        bumpBranchDomains();
        return branchMapper.toResponse(saved);
    }

    /**
     * Tác dụng: Xóa hoặc vô hiệu hóa bản ghi theo định danh đầu vào.
     * Input: Nhận Long id từ caller hoặc request.
     * Output: Không trả về dữ liệu; cập nhật trạng thái hoặc ném lỗi khi xử lý thất bại.
     */
    @Transactional
    public void delete(Long id) {
        Branch branch = find(id);
        branch.setStatus(BranchStatus.CLOSED);
        bumpBranchDomains();
    }

    /**
     * Tác dụng: Thực hiện logic getAllBranches của lớp hiện tại.
     * Input: Không có tham số đầu vào.
     * Output: Trả về List<BranchDTO.Response> theo kết quả xử lý.
     */
    @Transactional(readOnly = true)
    @Cacheable(
            value = "branchList",
            condition = "@cacheFeatureFlags.isEnabled('reference')",
            key = "@cacheEpoch.compositeEpoch(T(com.dat.ai_receptionist_web.cache.CacheDomain).BRANCH) + ':' + T(com.dat.ai_receptionist_web.util.CacheKeys).tenantPrefix() + ':all'",
            cacheManager = "redisCacheManager")
    public List<BranchDTO.Response> getAllBranches() {
        List<Branch> branches = branchRepository.findAll();
        return branchMapper.toResponseList(branches);
    }

    /**
     * Tác dụng: Thực hiện logic getBranchById của lớp hiện tại.
     * Input: Nhận Long idBranch từ caller hoặc request.
     * Output: Trả về BranchDTO.Response theo kết quả xử lý.
     */
    @Transactional(readOnly = true)
    @Cacheable(
            value = "branchDetail",
            condition = "@cacheFeatureFlags.isEnabled('reference')",
            key = "@cacheEpoch.compositeEpoch(T(com.dat.ai_receptionist_web.cache.CacheDomain).BRANCH) + ':' + T(com.dat.ai_receptionist_web.util.CacheKeys).detailKey(T(com.dat.ai_receptionist_web.context.TenantContext).requireTenantId(), T(com.dat.ai_receptionist_web.cache.CacheDomain).BRANCH, #idBranch) + ':basic'",
            cacheManager = "redisCacheManager")
    public BranchDTO.Response getBranchById(Long idBranch) {
        return branchMapper.toResponse(find(idBranch));
    }

    /**
     * Tác dụng: Thực hiện logic createBranch của lớp hiện tại.
     * Input: Nhận BranchDTO.CreateRequest request từ caller hoặc request.
     * Output: Trả về BranchDTO.Response theo kết quả xử lý.
     */
    @Transactional
    public BranchDTO.Response createBranch(BranchDTO.CreateRequest request) {
        return create(request);
    }

    /**
     * Tác dụng: Thực hiện logic updateBranch của lớp hiện tại.
     * Input: Nhận Long idBranch, BranchDTO.CreateRequest request từ caller hoặc request.
     * Output: Trả về BranchDTO.Response theo kết quả xử lý.
     */
    @Transactional
    public BranchDTO.Response updateBranch(Long idBranch, BranchDTO.CreateRequest request) {
        Branch branchToUpdate = find(idBranch);
        branchToUpdate.setName(request.name());
        branchToUpdate.setAddress(request.address());
        branchToUpdate.setHotline(request.hotline());
        branchToUpdate.setOpenedDate(request.openedDate());
        branchToUpdate.setStatus(request.status());

        Branch updatedBranch = branchRepository.save(branchToUpdate);
        bumpBranchDomains();
        return branchMapper.toResponse(updatedBranch);
    }

    /**
     * Tác dụng: Thực hiện logic deleteBranch của lớp hiện tại.
     * Input: Nhận Long idBranch từ caller hoặc request.
     * Output: Không trả về dữ liệu; cập nhật trạng thái hoặc ném lỗi khi xử lý thất bại.
     */
    @Transactional
    public void deleteBranch(Long idBranch) {
        delete(idBranch);
    }

    /**
     * Tác dụng: Tìm và trả về dữ liệu nội bộ theo điều kiện đầu vào.
     * Input: Nhận Long id từ caller hoặc request.
     * Output: Trả về Branch theo kết quả xử lý.
     */
    private Branch find(Long id) {
        return branchRepository.findById(id)
                .orElseThrow(() -> new ApiException(
                        CoreErrorCode.BRANCH_NOT_FOUND,
                        "Branch with id " + id + " not found"));
    }

    private void bumpBranchDomains() {
        if (cacheInvalidator != null) {
            cacheInvalidator.bumpCurrentTenantEpochAfterCommit(
                    CacheDomain.BRANCH,
                    CacheDomain.COURSE,
                    CacheDomain.SCHEDULE,
                    CacheDomain.SESSION
            );
        }
    }
}


