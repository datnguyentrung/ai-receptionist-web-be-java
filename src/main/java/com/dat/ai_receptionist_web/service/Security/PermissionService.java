package com.dat.ai_receptionist_web.service.Security;

import com.dat.ai_receptionist_web.cache.CacheDomain;
import com.dat.ai_receptionist_web.cache.CacheInvalidator;
import com.dat.ai_receptionist_web.domain.Security.Permission;
import com.dat.ai_receptionist_web.dto.PageResponse;
import com.dat.ai_receptionist_web.dto.Security.PermissionDTO;
import com.dat.ai_receptionist_web.enums.Security.PermissionClassification;
import com.dat.ai_receptionist_web.error.ApiException;
import com.dat.ai_receptionist_web.error.code.SecurityErrorCode;
import com.dat.ai_receptionist_web.mapper.Security.PermissionMapper;
import com.dat.ai_receptionist_web.repository.Security.PermissionRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Comparator;
import java.util.List;
import java.util.Set;

@Service
public class PermissionService {
    private final PermissionRepository repository;
    private final PermissionMapper mapper;
    private final PermissionCatalog catalog;
    private final PermissionAssignmentPolicy assignmentPolicy;
    private final PlatformOwnerService platformOwnerService;
    @Autowired(required = false)
    private CacheInvalidator cacheInvalidator;

    public PermissionService(PermissionRepository repository, PermissionMapper mapper) {
        this(repository, mapper, new PermissionCatalog(), null, null);
    }

    @Autowired
    public PermissionService(
            PermissionRepository repository,
            PermissionMapper mapper,
            PermissionCatalog catalog,
            PermissionAssignmentPolicy assignmentPolicy,
            PlatformOwnerService platformOwnerService
    ) {
        this.repository = repository;
        this.mapper = mapper;
        this.catalog = catalog != null ? catalog : new PermissionCatalog();
        this.assignmentPolicy = assignmentPolicy;
        this.platformOwnerService = platformOwnerService;
    }

    @Transactional(readOnly = true)
    @Cacheable(
            value = "permissionList",
            key = "@cacheEpoch.compositeGlobalEpoch(T(com.dat.ai_receptionist_web.cache.CacheDomain).PERMISSION) + ':' + T(com.dat.ai_receptionist_web.util.CacheKeys).globalPageable(#pageable)",
            cacheManager = "redisCacheManager")
    public PageResponse<PermissionDTO.SimpleResponse> list(Pageable pageable) {
        return PageResponse.of(repository.findAll(pageable), entity -> enrichSimple(mapper.toSimpleResponse(entity)));
    }

    @Transactional(readOnly = true)
    public List<PermissionDTO.Response> catalog(String targetRoleCode) {
        boolean isOwner = platformOwnerService != null && platformOwnerService.isCurrentUserPlatformOwner();
        Set<String> callerPermissions = assignmentPolicy != null
                ? assignmentPolicy.currentCallerPermissionsOrNull()
                : null;

        return repository.findAll(Sort.by("permissionId").ascending()).stream()
                .map(entity -> enrichResponse(entity, targetRoleCode, isOwner, callerPermissions))
                .filter(dto -> {
                    if (dto.classification() == PermissionClassification.INTERNAL) {
                        return false;
                    }
                    if (dto.classification() == PermissionClassification.PLATFORM_ONLY) {
                        return isOwner;
                    }
                    return true;
                })
                .sorted(Comparator
                        .comparingInt(PermissionDTO.Response::categoryOrder)
                        .thenComparingInt(PermissionDTO.Response::modelOrder)
                        .thenComparingInt(PermissionDTO.Response::displayOrder))
                .toList();
    }

    @Transactional(readOnly = true)
    public PermissionDTO.Response get(Integer id) {
        Permission entity = find(id);
        boolean isOwner = platformOwnerService != null && platformOwnerService.isCurrentUserPlatformOwner();
        Set<String> callerPermissions = assignmentPolicy != null
                ? assignmentPolicy.currentCallerPermissionsOrNull()
                : null;
        return enrichResponse(entity, null, isOwner, callerPermissions);
    }

    @Transactional
    public PermissionDTO.Response create(PermissionDTO.CreateRequest request) {
        Permission entity = new Permission();
        entity.setCode(request.code());
        entity.setModel(request.model());
        entity.setAction(request.action());
        entity.setDescription(request.description());
        PermissionDTO.Response response = mapper.toResponse(repository.save(entity));
        bumpPermissionAndRbacEpochs();
        return response;
    }

    @Transactional
    public PermissionDTO.Response update(Integer id, PermissionDTO.UpdateRequest request) {
        var entity = find(id);
        mapper.updateEntity(request, entity);
        PermissionDTO.Response response = mapper.toResponse(repository.save(entity));
        bumpPermissionAndRbacEpochs();
        return response;
    }

    @Transactional
    public void delete(Integer id) {
        var entity = find(id);
        repository.delete(entity);
        bumpPermissionAndRbacEpochs();
    }

    private void bumpPermissionAndRbacEpochs() {
        if (cacheInvalidator != null) {
            cacheInvalidator.bumpGlobalEpochAfterCommit(CacheDomain.PERMISSION, CacheDomain.RBAC);
        }
    }

    private PermissionDTO.SimpleResponse enrichSimple(PermissionDTO.SimpleResponse base) {
        if (base == null || base.code() == null) {
            return base;
        }
        return catalog.findPermission(base.code())
                .map(meta -> {
                    PermissionCatalog.ModelMeta modelMeta = catalog.getModel(meta.model());
                    return new PermissionDTO.SimpleResponse(
                            base.permissionId(),
                            base.code(),
                            base.model(),
                            base.action(),
                            meta.label(),
                            meta.description(),
                            modelMeta.category().name(),
                            modelMeta.category().getLabel(),
                            modelMeta.category().getDisplayOrder(),
                            modelMeta.label(),
                            modelMeta.description(),
                            modelMeta.modelOrder(),
                            meta.displayOrder(),
                            meta.classification(),
                            meta.classification() == PermissionClassification.BUSINESS,
                            meta.requires(),
                            meta.recommended()
                    );
                })
                .orElse(base);
    }

    private PermissionDTO.Response enrichResponse(
            Permission entity,
            String targetRoleCode,
            boolean isOwner,
            Set<String> callerPermissions
    ) {
        PermissionDTO.Response base = mapper.toResponse(entity);
        if (base == null || base.code() == null) {
            return base;
        }
        return catalog.findPermission(base.code())
                .map(meta -> {
                    PermissionCatalog.ModelMeta modelMeta = catalog.getModel(meta.model());
                    boolean assignable = assignmentPolicy == null
                            ? meta.classification() == PermissionClassification.BUSINESS
                            : assignmentPolicy.isAssignable(meta, targetRoleCode, isOwner, callerPermissions);
                    return new PermissionDTO.Response(
                            base.permissionId(),
                            base.code(),
                            base.model(),
                            base.action(),
                            meta.description(),
                            meta.label(),
                            modelMeta.category().name(),
                            modelMeta.category().getLabel(),
                            modelMeta.category().getDisplayOrder(),
                            modelMeta.label(),
                            modelMeta.description(),
                            modelMeta.modelOrder(),
                            meta.displayOrder(),
                            meta.classification(),
                            assignable,
                            meta.requires(),
                            meta.recommended()
                    );
                })
                .orElse(base);
    }

    private Permission find(Integer id) {
        return repository.findById(id).orElseThrow(() -> new ApiException(SecurityErrorCode.PERMISSION_NOT_FOUND));
    }
}
