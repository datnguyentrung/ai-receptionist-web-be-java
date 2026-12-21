package com.dat.ai_receptionist_web.service.Core;

import com.dat.ai_receptionist_web.cache.CacheDomain;
import com.dat.ai_receptionist_web.cache.CacheInvalidator;
import com.dat.ai_receptionist_web.context.TenantContext;
import com.dat.ai_receptionist_web.domain.Core.Position;
import com.dat.ai_receptionist_web.domain.Core.Person;
import com.dat.ai_receptionist_web.dto.Core.PositionDTO;
import com.dat.ai_receptionist_web.dto.PageResponse;
import com.dat.ai_receptionist_web.error.ApiException;
import com.dat.ai_receptionist_web.error.code.CoreErrorCode;
import com.dat.ai_receptionist_web.mapper.Core.PositionMapper;
import com.dat.ai_receptionist_web.repository.Core.PositionRepository;
import com.dat.ai_receptionist_web.repository.Core.PersonRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class PositionService {
    private final PositionRepository repository;
    private final PositionMapper mapper;
    private final PersonRepository personRepository;
    @Autowired(required = false)
    private CacheInvalidator cacheInvalidator;

    @Transactional(readOnly = true)
    @Cacheable(
            value = "positionList",
            condition = "@cacheFeatureFlags.isEnabled('reference') && (#pageable == null || #pageable.isUnpaged() || #pageable.pageNumber <= 5)",
            key = "@cacheEpoch.compositeEpoch(T(com.dat.ai_receptionist_web.cache.CacheDomain).POSITION, T(com.dat.ai_receptionist_web.cache.CacheDomain).PERSON) + ':' + T(com.dat.ai_receptionist_web.util.CacheKeys).pageable(#pageable)",
            cacheManager = "redisCacheManager")
    public PageResponse<PositionDTO.SimpleResponse> list(Pageable pageable) {
        var positions = repository.findAll(pageable);
        Map<UUID, Long> personCounts = getPersonCounts(positions.getContent().stream()
                .map(Position::getPositionId)
                .collect(Collectors.toSet()));
        return PageResponse.of(positions, position -> mapper.toSimpleResponse(
                position,
                personCounts.getOrDefault(position.getPositionId(), 0L)));
    }

    @Transactional(readOnly = true)
    @Cacheable(
            value = "positionDetail",
            condition = "@cacheFeatureFlags.isEnabled('reference')",
            key = "@cacheEpoch.compositeEpoch(T(com.dat.ai_receptionist_web.cache.CacheDomain).POSITION, T(com.dat.ai_receptionist_web.cache.CacheDomain).PERSON) + ':' + T(com.dat.ai_receptionist_web.util.CacheKeys).detailKey(T(com.dat.ai_receptionist_web.context.TenantContext).requireTenantId(), T(com.dat.ai_receptionist_web.cache.CacheDomain).POSITION, #id)",
            cacheManager = "redisCacheManager")
    public PositionDTO.Response get(UUID id) {
        Position position = find(id);
        return mapper.toResponse(position, repository.countPersonsByPositionId(position.getPositionId()));
    }

    @Transactional
    public PositionDTO.Response create(PositionDTO.CreateRequest request) {
        requireUniqueCode(request.code());
        Position position = mapper.toEntity(request);
        position.setCode(normalizeCode(request.code()));
        Position saved = repository.save(position);
        bumpPositionDomains();
        return mapper.toResponse(saved, 0L);
    }

    @Transactional
    public PositionDTO.Response update(UUID id, PositionDTO.UpdateRequest request) {
        Position position = find(id);
        String normalizedCode = normalizeCode(request.code());
        if (!position.getCode().equalsIgnoreCase(normalizedCode)) {
            requireUniqueCode(normalizedCode);
        }
        mapper.updateEntity(request, position);
        position.setCode(normalizedCode);
        Position saved = repository.save(position);
        bumpPositionDomains();
        return mapper.toResponse(saved, repository.countPersonsByPositionId(saved.getPositionId()));
    }

    @Transactional
    public void delete(UUID id) {
        Position position = find(id);
        position.setActive(false);
        bumpPositionDomains();
    }

    @Transactional
    public void assignPeople(UUID id, PositionDTO.AssignPeopleRequest request) {
        Position position = find(id);
        var personIds = new LinkedHashSet<>(request.personIds());
        List<Person> people = personRepository.findAllById(personIds);
        if (people.size() != personIds.size()) {
            throw new ApiException(CoreErrorCode.PERSON_NOT_FOUND);
        }
        people.forEach(person -> person.setPosition(position));
        personRepository.saveAll(people);
        bumpPositionDomains();
    }

    private void bumpPositionDomains() {
        if (cacheInvalidator != null) {
            cacheInvalidator.bumpCurrentTenantEpochAfterCommit(
                    CacheDomain.POSITION,
                    CacheDomain.PERSON,
                    CacheDomain.STAFF
            );
        }
    }

    private Position find(UUID id) {
        return repository.findById(id)
                .orElseThrow(() -> new ApiException(CoreErrorCode.POSITION_NOT_FOUND));
    }

    private void requireUniqueCode(String code) {
        if (repository.existsByCodeIgnoreCase(normalizeCode(code))) {
            throw new ApiException(CoreErrorCode.POSITION_CODE_ALREADY_EXISTS);
        }
    }

    private String normalizeCode(String code) {
        return code == null ? null : code.trim().toUpperCase();
    }

    private Map<UUID, Long> getPersonCounts(Set<UUID> positionIds) {
        if (positionIds.isEmpty()) {
            return Map.of();
        }
        return repository.countPersonsByPositionIds(positionIds).stream()
                .collect(Collectors.toMap(
                        PositionRepository.PersonCountByPosition::getPositionId,
                        PositionRepository.PersonCountByPosition::getPersonCount));
    }
}
