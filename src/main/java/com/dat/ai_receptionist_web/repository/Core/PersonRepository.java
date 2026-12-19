package com.dat.ai_receptionist_web.repository.Core;

import com.dat.ai_receptionist_web.domain.Core.Person;
import org.springframework.data.domain.*;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.*;

public interface PersonRepository extends JpaRepository<Person, UUID>, JpaSpecificationExecutor<Person> {
    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from Person p where p.personId = :id")
    Optional<Person> lockForParticipation(@Param("id") UUID id);
    java.util.Optional<Person> findByTenantIdAndPersonId(UUID tenantId,UUID personId);

    Page<Person> findAllByTenantId(UUID tenantId, Pageable pageable);
    List<Person> findAllByTenantIdAndStatus(UUID tenantId, com.dat.ai_receptionist_web.enums.Core.PersonStatus status);
    Page<Person> findByTenantIdAndFullNameContainingIgnoreCaseOrTenantIdAndPersonCodeContainingIgnoreCase(
            UUID tenantId1, String fullName, UUID tenantId2, String personCode, Pageable pageable);
    boolean existsByNationalCode(String nationalCode);
    boolean existsByPersonCode(String personCode);
    Optional<Person> findByPersonCodeIgnoreCase(String personCode);

    @Query("select p from Person p where upper(p.personCode) in :personCodes")
    List<Person> findAllByPersonCodeUpperIn(@Param("personCodes") Set<String> personCodes);

    @Query("select p.personId from Person p where upper(p.personCode) = upper(:personCode)")
    List<UUID> findPersonIdsByPersonCode(@Param("personCode") String personCode);

    @Query(value = """
        select
            p.person_id as "personId",
            p.full_name as "fullName",
            p.person_code as "personCode",
            p.face_image_path as "faceImagePath",
            (p.face_embedding <=> cast(:embedding as vector)) as "distance"
        from core.person p
        where p.face_embedding is not null
          and p.status = 'ACTIVE'
        order by p.face_embedding <=> cast(:embedding as vector)
        limit 1
        """, nativeQuery = true)
    List<NearestFaceMatchProjection> findNearestFaceMatch(@Param("embedding") String embedding);

    @Query("""
        select p.personId as personId, p.faceImagePath as faceImagePath
        from Person p
        where p.faceImagePath is not null
    """)
    Page<PersonAvatarProjection> findPersonAvatarProjections(Pageable pageable);

    Page<Person> findByFullNameContainingIgnoreCaseOrPersonCodeContainingIgnoreCase(
            String fullName, String personCode, Pageable pageable);

    Page<Person> findByPosition_PositionId(UUID positionId, Pageable pageable);

    @Query("""
        select p from Person p
        left join p.position pos
        where p.tenantId = :tenantId
          and p.status = com.dat.ai_receptionist_web.enums.Core.PersonStatus.ACTIVE
          and (pos is null or upper(pos.code) <> 'STUDENT')
          and (:keyword = '' or lower(p.fullName) like lower(concat('%', :keyword, '%'))
               or lower(p.personCode) like lower(concat('%', :keyword, '%')))
    """)
    Page<Person> findEligibleCoaches(
            @Param("tenantId") UUID tenantId,
            @Param("keyword") String keyword,
            Pageable pageable);

    interface NearestFaceMatchProjection {
        UUID getPersonId();
        String getFullName();
        String getPersonCode();
        String getFaceImagePath();
        Double getDistance();
    }

    interface PersonAvatarProjection {
        UUID getPersonId();
        String getFaceImagePath();
    }
}
