package com.dat.ai_receptionist_web.service.Core;

import com.dat.ai_receptionist_web.cache.CacheDomain;
import com.dat.ai_receptionist_web.cache.CacheInvalidator;
import com.dat.ai_receptionist_web.context.TenantContext;
import com.dat.ai_receptionist_web.client.PythonBackendClient;
import com.dat.ai_receptionist_web.client.PythonBackendClient.PythonBackendClientException;
import com.dat.ai_receptionist_web.domain.Core.Person;
import com.dat.ai_receptionist_web.domain.Core.Position;
import com.dat.ai_receptionist_web.domain.Finance.Wallet;
import com.dat.ai_receptionist_web.dto.Core.PersonDTO;
import com.dat.ai_receptionist_web.dto.Core.PersonListFilter;
import com.dat.ai_receptionist_web.dto.PageResponse;
import com.dat.ai_receptionist_web.enums.Core.PersonStatus;
import com.dat.ai_receptionist_web.enums.Finance.WalletStatus;
import com.dat.ai_receptionist_web.enums.Security.PermissionDefinition;
import com.dat.ai_receptionist_web.error.ApiException;
import com.dat.ai_receptionist_web.error.ErrorCode;
import com.dat.ai_receptionist_web.error.code.CoreErrorCode;
import com.dat.ai_receptionist_web.error.code.GeneralErrorCode;
import com.dat.ai_receptionist_web.mapper.Core.PersonMapper;
import com.dat.ai_receptionist_web.repository.Core.PersonRepository;
import com.dat.ai_receptionist_web.repository.Core.PositionRepository;
import com.dat.ai_receptionist_web.repository.Finance.WalletRepository;
import com.dat.ai_receptionist_web.service.Finance.WalletAccessPolicy;
import com.dat.ai_receptionist_web.service.Notification.TransactionAfterCommitExecutor;
import com.dat.ai_receptionist_web.service.Security.access.AccessContext;
import com.dat.ai_receptionist_web.service.Security.access.CurrentAccessContextResolver;
import com.dat.ai_receptionist_web.specification.PersonSpecification;
import com.dat.ai_receptionist_web.util.AccountUtil;
import com.dat.ai_receptionist_web.util.SecurityUtil;
import com.dat.ai_receptionist_web.util.converter.NameConverter;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.data.domain.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.math.BigDecimal;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Slf4j
public class PersonService {
    private final PersonRepository personRepository;
    private final WalletRepository walletRepository;
    private final PersonMapper personMapper;
    private final PersonCodePolicy personCodePolicy;
    private final PositionRepository positionRepository;
    private final PythonBackendClient pythonBackendClient;
    private final SupabaseStorageService supabaseStorageService;
    private final PersonAvatarUrlCacheService avatarUrlCacheService;
    private final PersonFaceImageUrlResolver faceImageUrlResolver;
    @Autowired(required = false)
    private CurrentAccessContextResolver accessContextResolver;
    @Autowired(required = false)
    private WalletAccessPolicy walletAccessPolicy;
    @Autowired(required = false)
    private CacheInvalidator cacheInvalidator;

    @Value("${face.match-threshold:${FACE_MATCH_THRESHOLD:0.70}}")
    private float faceMatchThreshold = 0.70f;

    @jakarta.persistence.PersistenceContext
    private jakarta.persistence.EntityManager entityManager;

    /**
     * Tác dụng: Tạo mới bản ghi và trả về dữ liệu sau khi tạo.
     * Input: Nhận PersonDTO.CreateRequest request từ caller hoặc request.
     * Output: Trả về PersonDTO.Response theo kết quả xử lý.
     */
    @Transactional
    public PersonDTO.Response create(PersonDTO.CreateRequest request) {
        if (request.nationalCode() != null && personRepository.existsByNationalCode(request.nationalCode())) {
            throw new ApiException(
                    CoreErrorCode.NATIONAL_CODE_ALREADY_EXISTS);
        }
        if (personRepository.existsByPersonCode(AccountUtil.getUserCode(request.fullName(), request.birthDate(), "VQ"))) {
            throw new ApiException(
                    CoreErrorCode.PERSON_CODE_ALREADY_EXISTS);
        }
        Position position = resolvePosition(request.positionId());
        Person person = personMapper.toEntity(request);
        person.setFullName(NameConverter.formatVietnameseName(request.fullName()));
        person.setPersonCode(AccountUtil.getUserCode(request.fullName(), request.birthDate(), "VQ"));
        person.setPosition(position);
        person = personRepository.save(person);
        walletRepository.save(Wallet.builder()
                .person(person)
                .balance(BigDecimal.ZERO)
                .status(WalletStatus.ACTIVE)
                .build());
        bumpPersonCrossDomains();
        return personMapper.toResponse(person);
    }

    /**
     * Tác dụng: Thực hiện logic search của lớp hiện tại.
     * Input: Nhận String query, Pageable pageable từ caller hoặc request.
     * Output: Trả về Page<PersonDTO.Response> theo kết quả xử lý.
     */
    @Transactional(readOnly = true)
    public Page<PersonDTO.Response> search(String query, Pageable pageable) {
        UUID tenantId = com.dat.ai_receptionist_web.context.TenantContext.requireTenantId();
        Page<Person> people = query == null || query.isBlank()
                ? personRepository.findAllByTenantId(tenantId, pageable)
                : personRepository.findByTenantIdAndFullNameContainingIgnoreCaseOrTenantIdAndPersonCodeContainingIgnoreCase(
                        tenantId, query.trim(), tenantId, query.trim(), pageable);
        return people.map(personMapper::toResponse);
    }

    /**
     * Tác dụng: Lấy danh sách bản ghi theo điều kiện phân trang.
     * Input: Nhận Pageable pageable từ caller hoặc request.
     * Output: Trả về PageResponse<PersonDTO.SimpleResponse> theo kết quả xử lý.
     */
    @Transactional(readOnly = true)
    public PageResponse<PersonDTO.SimpleResponse> list(Pageable pageable) {
        return list(new PersonListFilter(null, null, null, null, null, null, null), pageable);
    }

    @Transactional(readOnly = true)
    public PageResponse<PersonDTO.SimpleResponse> list(UUID positionId, Pageable pageable) {
        return list(new PersonListFilter(positionId, null, null, null, null, null, null), pageable);
    }

    @Transactional(readOnly = true)
    public PageResponse<PersonDTO.SimpleResponse> list(PersonListFilter filter, Pageable pageable) {
        return PageResponse.of(personRepository.findAll(PersonSpecification.matching(filter), pageable),
                personMapper::toSimpleResponse);
    }

    /**
     * Tác dụng: Lấy chi tiết một bản ghi theo khóa định danh.
     * Input: Nhận UUID id từ caller hoặc request.
     * Output: Trả về PersonDTO.Response theo kết quả xử lý.
     */
    @Transactional(readOnly = true)
    @Cacheable(
            cacheManager = "redisCacheManager",
            value = "personDetail",
            key = "T(com.dat.ai_receptionist_web.util.CacheKeys).epochKey(T(com.dat.ai_receptionist_web.context.TenantContext).requireTenantId(), T(com.dat.ai_receptionist_web.cache.CacheDomain).PERSON, @cacheEpoch.currentEpoch(T(com.dat.ai_receptionist_web.cache.CacheDomain).PERSON), 'get', T(com.dat.ai_receptionist_web.util.CacheKeys).hash(#id, #root.target.viewerScopeKey()))",
            condition = "@cacheFeatureFlags.isEnabled('person') and #id != null",
            unless = "#result == null"
    )
    public PersonDTO.Response get(UUID id) {
        Person person = personRepository.findById(id)
                .orElseThrow(() -> new ApiException(CoreErrorCode.PERSON_NOT_FOUND));
        return withCapabilities(personMapper.toResponse(person), person.getPersonId());
    }

    /** Resolves a person code for a profile flow, optionally restricting it to students. */
    @Transactional(readOnly = true)
    @Cacheable(
            cacheManager = "redisCacheManager",
            value = "personDetail",
            key = "T(com.dat.ai_receptionist_web.util.CacheKeys).epochKey(T(com.dat.ai_receptionist_web.context.TenantContext).requireTenantId(), T(com.dat.ai_receptionist_web.cache.CacheDomain).PERSON, @cacheEpoch.currentEpoch(T(com.dat.ai_receptionist_web.cache.CacheDomain).PERSON), 'getByCode', T(com.dat.ai_receptionist_web.util.CacheKeys).hash(#personCode == null ? '' : #personCode.trim().toLowerCase(), #studentOnly, #root.target.viewerScopeKey()))",
            condition = "@cacheFeatureFlags.isEnabled('person') and #personCode != null",
            unless = "#result == null"
    )
    public PersonDTO.Response getByCode(String personCode, boolean studentOnly) {
        Person person = personRepository.findByPersonCodeIgnoreCase(personCode.trim())
                .orElseThrow(() -> new ApiException(CoreErrorCode.PERSON_NOT_FOUND));
        if (studentOnly) requireStudent(person);
        return withCapabilities(personMapper.toResponse(person), person.getPersonId());
    }

    public String viewerScopeKey() {
        ViewerFlags flags = resolveViewerFlags();
        if (flags == null) {
            return "anon";
        }
        boolean includeActivePerson = flags.canViewWallet() && !flags.isFinanceStaff();
        return (includeActivePerson ? String.valueOf(flags.activePersonId()) : "-")
                + ":" + flags.canUpdate() + ":" + flags.canDelete()
                + ":" + flags.canViewWallet() + ":" + flags.isFinanceStaff();
    }

    private void bumpPersonCrossDomains() {
        bumpDomains(
                CacheDomain.PERSON,
                CacheDomain.LEAD,
                CacheDomain.ENROLLMENT,
                CacheDomain.STAFF,
                CacheDomain.SCHEDULE,
                CacheDomain.SESSION,
                CacheDomain.MARKETING
        );
    }

    private void bumpDomains(CacheDomain... domains) {
        if (cacheInvalidator == null) {
            return;
        }
        cacheInvalidator.bumpCurrentTenantEpochAfterCommit(domains);
    }

    private PersonDTO.Response withCapabilities(PersonDTO.Response base, UUID personId) {
        if (base == null) {
            return null;
        }
        ViewerFlags flags = resolveViewerFlags();
        if (flags == null) {
            return base;
        }
        boolean canManageFaceEmbedding = flags.canUpdate();
        boolean canViewWallet = flags.canViewWallet()
                && (flags.isFinanceStaff()
                || walletAccessPolicy == null
                || personId.equals(flags.activePersonId()));
        return base.withCapabilities(new PersonDTO.Capabilities(
                flags.canUpdate(), flags.canDelete(), canManageFaceEmbedding, canViewWallet));
    }

    private ViewerFlags resolveViewerFlags() {
        if (accessContextResolver == null || SecurityUtil.getJwt().isEmpty()) {
            return null;
        }
        AccessContext context = accessContextResolver.current();
        if (context == null) {
            return null;
        }
        boolean canUpdate = context.hasPermission(PermissionDefinition.PERSON_UPDATE.getCode());
        boolean canDelete = context.hasPermission(PermissionDefinition.PERSON_DELETE.getCode());
        boolean canViewWallet = context.hasPermission(PermissionDefinition.WALLET_READ.getCode());
        boolean isFinanceStaff = walletAccessPolicy != null && walletAccessPolicy.isFinanceStaff(context);
        return new ViewerFlags(context.activePersonId(), canUpdate, canDelete, canViewWallet, isFinanceStaff);
    }

    private record ViewerFlags(
            UUID activePersonId,
            boolean canUpdate,
            boolean canDelete,
            boolean canViewWallet,
            boolean isFinanceStaff
    ) {
    }

    @Transactional(readOnly = true)
    public void requireStudent(UUID personId) {
        requireStudent(find(personId));
    }

    private static void requireStudent(Person person) {
        if (person.getPosition() == null || !"STUDENT".equalsIgnoreCase(person.getPosition().getCode())) {
            throw new ApiException(CoreErrorCode.PERSON_NOT_FOUND);
        }
    }

    /**
     * Tác dụng: Cập nhật bản ghi hiện có và trả về dữ liệu sau khi cập nhật.
     * Input: Nhận UUID id, PersonDTO.UpdateRequest request từ caller hoặc request.
     * Output: Trả về PersonDTO.Response theo kết quả xử lý.
     */
    @Transactional
    public PersonDTO.Response update(UUID id, PersonDTO.UpdateRequest request) {
        Person person = find(id);
        if (request.personCode() != null && !request.personCode().isBlank()) {
            personCodePolicy.validateFormat(request.personCode());
        }
        person.setPosition(resolvePosition(request.positionId()));
        personMapper.updateEntity(request, person);
        Person saved = personRepository.save(person);
        bumpPersonCrossDomains();
        return personMapper.toResponse(saved);
    }

    /**
     * Tác dụng: Xóa hoặc vô hiệu hóa bản ghi theo định danh đầu vào.
     * Input: Nhận UUID id từ caller hoặc request.
     * Output: Không trả về dữ liệu; cập nhật trạng thái hoặc ném lỗi khi xử lý thất bại.
     */
    @Transactional
    public void delete(UUID id) {
        Person person = find(id);
        person.setStatus(PersonStatus.INACTIVE);
        bumpPersonCrossDomains();
    }

    /**
     * Tác dụng: Tìm và trả về dữ liệu nội bộ theo điều kiện đầu vào.
     * Input: Nhận UUID id từ caller hoặc request.
     * Output: Trả về Person theo kết quả xử lý.
     */
    private Person find(UUID id) {
        return personRepository.findById(id)
                .orElseThrow(() -> new ApiException(CoreErrorCode.PERSON_NOT_FOUND));
    }

    private Position resolvePosition(UUID positionId) {
        if (positionId == null) {
            return null;
        }
        return positionRepository.findById(positionId)
                .orElseThrow(() -> new ApiException(CoreErrorCode.POSITION_NOT_FOUND));
    }

    @Transactional(readOnly = true)
    public PersonDTO.Response identifyPerson(MultipartFile file, String personCode) {
        if (file != null && !file.isEmpty()) {
            PythonBackendClient.FaceEmbeddingResponse embeddingResponse = generateFaceEmbedding(file);
            NearestPersonMatch nearestPerson = findNearestPersonByEmbedding(embeddingResponse.embedding());
            if (nearestPerson.personId() == null) {
                throw new ApiException(CoreErrorCode.FACE_NOT_MATCHED);
            }
            return personMapper.toResponse(find(nearestPerson.personId()));
        }

        if (!StringUtils.hasText(personCode)) {
            throw new ApiException(CoreErrorCode.INVALID_IDENTIFICATION_REQUEST);
        }
        List<UUID> personIds = personRepository.findPersonIdsByPersonCode(personCode.trim());
        if (personIds.isEmpty()) {
            throw new ApiException(CoreErrorCode.PERSON_NOT_FOUND);
        }
        if (personIds.size() > 1) {
            throw new ApiException(CoreErrorCode.FACE_CHECK_IN_PERSON_TYPE_INVALID);
        }
        return personMapper.toResponse(find(personIds.getFirst()));
    }

    @Transactional
    public PersonDTO.FaceEmbeddingUpdateResponse updateFaceEmbedding(MultipartFile file, UUID personId) {
        String operationId = UUID.randomUUID().toString();
        long startedAt = System.nanoTime();
        long validationStartedAt = System.nanoTime();
        Person person = find(personId);
        SupabaseStorageService.ValidatedImage image = supabaseStorageService.validateImage(file);
        long validationMs = elapsedMillis(validationStartedAt);
        long pythonStartedAt = System.nanoTime();
        PythonBackendClient.FaceEmbeddingResponse response = requestFaceEmbedding(file, operationId);
        long pythonMs = elapsedMillis(pythonStartedAt);
        float[] embedding = toEmbeddingArray(response);
        String oldPath = person.getFaceImagePath();
        String uploadedPath = null;
        try {
            long storageStartedAt = System.nanoTime();
            uploadedPath = supabaseStorageService.uploadPersonFaceImage(personId, image);
            long storageMs = elapsedMillis(storageStartedAt);
            person.setFaceEmbedding(embedding);
            person.setFaceImagePath(uploadedPath);
            long databaseStartedAt = System.nanoTime();
            Person savedPerson = personRepository.saveAndFlush(person);
            long databaseMs = elapsedMillis(databaseStartedAt);
            registerStorageCompensation(savedPerson.getPersonId(), uploadedPath, oldPath);
            long signedUrlStartedAt = System.nanoTime();
            String avatarUrl = supabaseStorageService.createSignedUrl(savedPerson.getFaceImagePath());
            long signedUrlMs = elapsedMillis(signedUrlStartedAt);
            TransactionAfterCommitExecutor.afterSuccessfulCommit(
                    () -> avatarUrlCacheService.put(savedPerson.getPersonId(), avatarUrl));
            bumpDomains(CacheDomain.PERSON);
            PersonDTO.FaceEmbeddingUpdateResponse result = new PersonDTO.FaceEmbeddingUpdateResponse(
                    savedPerson.getPersonId(),
                    response.dimension(),
                    response.model(),
                    savedPerson.getFaceImagePath(),
                    avatarUrl,
                    savedPerson.getUpdatedAt()
            );
            log.info("FACE_EMBEDDING_UPDATE_COMPLETED operationId={} personId={} imageBytes={} timings={validationMs={},pythonMs={},storageMs={},databaseMs={},signedUrlMs={},totalMs={}}",
                    operationId, personId, image.bytes().length, validationMs, pythonMs, storageMs,
                    databaseMs, signedUrlMs, elapsedMillis(startedAt));
            return result;
        } catch (RuntimeException exception) {
            if (uploadedPath != null) {
                cleanupObjectAfterFailure(personId, uploadedPath, "immediate rollback");
            }
            log.warn("FACE_EMBEDDING_UPDATE_FAILED operationId={} personId={} imageBytes={} totalMs={} error={}",
                    operationId, personId, image.bytes().length, elapsedMillis(startedAt), exception.getClass().getSimpleName());
            throw exception;
        }
    }

    @Transactional
    public void deleteFaceEmbedding(UUID personId) {
        Person person = find(personId);
        String oldPath = person.getFaceImagePath();
        person.setFaceEmbedding(null);
        person.setFaceImagePath(null);
        personRepository.saveAndFlush(person);
        TransactionAfterCommitExecutor.afterSuccessfulCommit(() -> {
            avatarUrlCacheService.remove(personId);
            cleanupObjectAfterFailure(personId, oldPath, "delete after commit");
        });
        bumpDomains(CacheDomain.PERSON);
    }

    @Transactional(readOnly = true)
    public PersonDTO.FaceImageUrlResponse getFaceImageUrl(UUID personId) {
        Person person = find(personId);
        return new PersonDTO.FaceImageUrlResponse(
                faceImageUrlResolver.resolve(person.getPersonId(), person.getFaceImagePath()));
    }

    public PythonBackendClient.FaceEmbeddingResponse generateFaceEmbedding(MultipartFile file) {
        supabaseStorageService.validateImage(file);
        return requestFaceEmbedding(file);
    }

    private PythonBackendClient.FaceEmbeddingResponse requestFaceEmbedding(MultipartFile file) {
        return requestFaceEmbedding(file, UUID.randomUUID().toString());
    }

    private PythonBackendClient.FaceEmbeddingResponse requestFaceEmbedding(MultipartFile file, String requestId) {
        try {
            return pythonBackendClient.generateFaceEmbedding(file, requestId);
        } catch (PythonBackendClientException exception) {
            throw new ApiException(resolvePythonBackendErrorCode(exception));
        }
    }

    private static long elapsedMillis(long startedAtNanos) {
        return (System.nanoTime() - startedAtNanos) / 1_000_000;
    }

    @Transactional(readOnly = true)
    public NearestPersonMatch findNearestPersonByEmbedding(List<Float> embeddingVector) {
        return findNearestPersonByEmbedding(embeddingVector, faceMatchThreshold);
    }

    @Transactional(readOnly = true)
    public NearestPersonMatch findNearestPersonByEmbedding(List<Float> embeddingVector, float threshold) {
        if (embeddingVector == null || embeddingVector.isEmpty()) {
            return new NearestPersonMatch(null, 0.0f);
        }
        if (entityManager != null) {
            entityManager.createNativeQuery("SET LOCAL hnsw.iterative_scan = relaxed_order").executeUpdate();
        }
        List<PersonRepository.NearestFaceMatchProjection> matches =
                personRepository.findNearestFaceMatch(toPgVectorLiteral(embeddingVector));
        if (matches.isEmpty()) {
            return new NearestPersonMatch(null, 0.0f);
        }
        PersonRepository.NearestFaceMatchProjection match = matches.getFirst();
        float distance = match.getDistance() == null ? 1.0f : match.getDistance().floatValue();
        float confidence = Math.max(0.0f, Math.min(1.0f, 1.0f - distance));
        return confidence < threshold
                ? new NearestPersonMatch(null, confidence)
                : new NearestPersonMatch(
                        match.getPersonId(),
                        confidence,
                        match.getFullName(),
                        match.getPersonCode(),
                        match.getFaceImagePath()
                );
    }

    private ErrorCode resolvePythonBackendErrorCode(PythonBackendClientException exception) {
        ErrorCode backendError = resolveFaceEmbeddingErrorCode(exception.getBackendErrorCode());
        if (backendError != null) {
            return backendError;
        }
        return exception.getFailureType().isUnavailable()
                ? CoreErrorCode.PYTHON_BACKEND_UNAVAILABLE
                : CoreErrorCode.PYTHON_BACKEND_ERROR;
    }

    private static ErrorCode resolveFaceEmbeddingErrorCode(String backendErrorCode) {
        if (!StringUtils.hasText(backendErrorCode)) {
            return null;
        }
        if ("FILE_TOO_LARGE".equalsIgnoreCase(backendErrorCode.trim())) {
            return GeneralErrorCode.FILE_TOO_LARGE;
        }
        try {
            return switch (CoreErrorCode.valueOf(backendErrorCode.trim().toUpperCase(Locale.ROOT))) {
                case INVALID_IMAGE_FILE, EMPTY_IMAGE_FILE, UNSUPPORTED_IMAGE_TYPE,
                     IMAGE_DECODE_FAILED, FACE_NOT_DETECTED, MULTIPLE_FACES_DETECTED,
                     FACE_EMBEDDING_FAILED, INVALID_EMBEDDING, MODEL_NOT_INITIALIZED ->
                        CoreErrorCode.valueOf(backendErrorCode.trim().toUpperCase(Locale.ROOT));
                default -> null;
            };
        } catch (IllegalArgumentException exception) {
            return null;
        }
    }

    private static float[] toEmbeddingArray(PythonBackendClient.FaceEmbeddingResponse response) {
        if (response.dimension() == null || response.dimension() != 512
                || response.embedding() == null || response.embedding().size() != 512) {
            throw new ApiException(CoreErrorCode.INVALID_EMBEDDING);
        }
        float[] embedding = new float[512];
        for (int index = 0; index < embedding.length; index++) {
            Float value = response.embedding().get(index);
            if (value == null || !Float.isFinite(value)) {
                throw new ApiException(CoreErrorCode.INVALID_EMBEDDING);
            }
            embedding[index] = value;
        }
        return embedding;
    }

    private static String toPgVectorLiteral(List<Float> embeddingVector) {
        StringBuilder vector = new StringBuilder("[");
        for (int index = 0; index < embeddingVector.size(); index++) {
            Float value = embeddingVector.get(index);
            if (value == null || !Float.isFinite(value)) {
                throw new ApiException(CoreErrorCode.INVALID_EMBEDDING);
            }
            if (index > 0) {
                vector.append(',');
            }
            vector.append(value);
        }
        return vector.append(']').toString();
    }

    public record NearestPersonMatch(
            UUID personId,
            float confidence,
            String fullName,
            String personCode,
            String faceImagePath
    ) {
        public NearestPersonMatch(UUID personId, float confidence) {
            this(personId, confidence, null, null, null);
        }
    }

    private void registerStorageCompensation(UUID personId, String uploadedPath, String oldPath) {
        if (oldPath != null && !oldPath.equals(uploadedPath)) {
            TransactionAfterCommitExecutor.afterSuccessfulCommit(
                    () -> cleanupObjectAfterFailure(personId, oldPath, "replace after commit"));
        }
        TransactionAfterCommitExecutor.afterRollback(
                () -> cleanupObjectAfterFailure(personId, uploadedPath, "transaction rollback"));
    }

    private void cleanupObjectAfterFailure(UUID personId, String objectPath, String stage) {
        if (!StringUtils.hasText(objectPath)) {
            return;
        }
        try {
            supabaseStorageService.deleteObject(objectPath);
        } catch (RuntimeException cleanupException) {
            log.error("Face-image cleanup failed: personId={}, objectPath={}, stage={}, exceptionType={}",
                    personId, objectPath, stage, cleanupException.getClass().getSimpleName(), cleanupException);
        }
    }
}
