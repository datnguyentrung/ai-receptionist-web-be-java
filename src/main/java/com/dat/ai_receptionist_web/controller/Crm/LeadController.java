package com.dat.ai_receptionist_web.controller.Crm;

import com.dat.ai_receptionist_web.dto.Crm.LeadDTO;
import com.dat.ai_receptionist_web.dto.PageResponse;
import com.dat.ai_receptionist_web.service.Crm.LeadLifecycleService;
import com.dat.ai_receptionist_web.service.Crm.LeadService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/leads")
@RequiredArgsConstructor
public class LeadController {
    private final LeadService service;
    private final LeadLifecycleService lifecycleService;

    /**
     * Lấy danh sách khách hàng tiềm năng theo bộ lọc và phân trang.
     */
    @GetMapping
    @PreAuthorize(
            "hasAuthority(T(com.dat.ai_receptionist_web.enums.Security.PermissionDefinition).LEAD_READ.getCode())")
    public PageResponse<LeadDTO.SimpleResponse> list(
            @org.springframework.web.bind.annotation.RequestParam(required = false) String search,
            @org.springframework.web.bind.annotation.RequestParam(required = false) com.dat.ai_receptionist_web.enums.Crm.LeadStatus status,
            @org.springframework.web.bind.annotation.RequestParam(required = false) com.dat.ai_receptionist_web.enums.Crm.LeadAcquisitionSource acquisitionSource,
            @org.springframework.web.bind.annotation.RequestParam(required = false) com.dat.ai_receptionist_web.enums.Crm.LeadIntakeChannel intakeChannel,
            @org.springframework.web.bind.annotation.RequestParam(required = false) Boolean tbotAssisted,
            Pageable pageable
    ) {
        return service.list(new LeadDTO.ListFilter(search, status, acquisitionSource, intakeChannel, tbotAssisted), pageable);
    }

    /**
     * Tìm kiếm người giới thiệu (user ACTIVE có membership ACTIVE trong tenant hiện tại).
     */
    @GetMapping("/referrers")
    @PreAuthorize("isAuthenticated()")
    public PageResponse<LeadDTO.ReferrerOption> listReferrers(
            @org.springframework.web.bind.annotation.RequestParam(required = false) String search,
            Pageable pageable
    ) {
        return service.listReferrers(search, pageable);
    }

    /**
     * Lấy chi tiết một khách hàng tiềm năng.
     */
    @GetMapping("/{id}")
    @PreAuthorize(
            "hasAuthority(T(com.dat.ai_receptionist_web.enums.Security.PermissionDefinition).LEAD_READ.getCode())")
    public LeadDTO.Response get(@PathVariable UUID id) {
        return service.get(id);
    }

    /**
     * Tạo mới một khách hàng tiềm năng.
     */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority(T(com.dat.ai_receptionist_web.enums.Security.PermissionDefinition).LEAD_CREATE.getCode())")
    public LeadDTO.Response create(@Valid @RequestBody LeadDTO.CreateRequest request) {
        return service.create(request);
    }

    /**
     * Cập nhật toàn bộ thông tin của một khách hàng tiềm năng.
     */
    @PutMapping("/{id}")
    @PreAuthorize(
            "hasAuthority(T(com.dat.ai_receptionist_web.enums.Security.PermissionDefinition).LEAD_UPDATE.getCode())")
    public LeadDTO.Response update(
            @PathVariable UUID id,
            @Valid @RequestBody LeadDTO.UpdateRequest request
    ) {
        return service.update(
                id,
                request
        );
    }

    /**
     * Gắn hoặc thay đổi người phụ trách khách hàng tiềm năng.
     */
    @PatchMapping("/{id}/assignee")
    @PreAuthorize(
            "hasAuthority(T(com.dat.ai_receptionist_web.enums.Security.PermissionDefinition).LEAD_UPDATE.getCode())")
    public LeadDTO.Response assign(
            @PathVariable UUID id,
            @Valid @RequestBody LeadDTO.AssignRequest request
    ) {
        return service.assign(id, request.assignedUserId(), request.assignedPersonId());
    }

    /**
     * Xác nhận đã liên hệ tư vấn khách hàng tiềm năng.
     */
    @PostMapping("/{id}/contact")
    @PreAuthorize(
            "hasAuthority(T(com.dat.ai_receptionist_web.enums.Security.PermissionDefinition).LEAD_UPDATE.getCode())")
    public LeadDTO.Response confirmContact(@PathVariable UUID id) {
        return lifecycleService.confirmContact(id);
    }

    /**
     * Đánh dấu khách hàng ngừng chăm sóc (LOST).
     */
    @PostMapping("/{id}/lost")
    @PreAuthorize(
            "hasAuthority(T(com.dat.ai_receptionist_web.enums.Security.PermissionDefinition).LEAD_UPDATE.getCode())")
    public LeadDTO.Response markLost(@PathVariable UUID id) {
        return lifecycleService.markLost(id);
    }

    /**
     * Mở lại chăm sóc khách hàng từ trạng thái LOST.
     */
    @PostMapping("/{id}/reopen")
    @PreAuthorize(
            "hasAuthority(T(com.dat.ai_receptionist_web.enums.Security.PermissionDefinition).LEAD_UPDATE.getCode())")
    public LeadDTO.Response reopen(@PathVariable UUID id) {
        return lifecycleService.reopen(id);
    }

    /**
     * Chuyển đổi khách hàng sang trạng thái đã ghi danh chính thức (CONVERTED).
     */
    @PostMapping("/{id}/convert")
    @PreAuthorize(
            "hasAuthority(T(com.dat.ai_receptionist_web.enums.Security.PermissionDefinition).LEAD_UPDATE.getCode())")
    public LeadDTO.Response convert(
            @PathVariable UUID id,
            @RequestBody(required = false) LeadDTO.ConvertRequest request
    ) {
        return lifecycleService.convertToOfficial(id, request != null ? request.convertedPersonId() : null);
    }

    /**
     * Xóa một khách hàng tiềm năng chưa có lịch học thử.
     */
    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize(
            "hasAuthority(T(com.dat.ai_receptionist_web.enums.Security.PermissionDefinition).LEAD_DELETE.getCode())")
    public void delete(@PathVariable UUID id) {
        service.delete(id);
    }
}
