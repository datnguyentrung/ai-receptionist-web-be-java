package com.dat.ai_receptionist_web.service.Core;

import com.dat.ai_receptionist_web.cache.CacheDomain;
import com.dat.ai_receptionist_web.cache.CacheInvalidator;
import com.dat.ai_receptionist_web.domain.Core.Person;
import com.dat.ai_receptionist_web.domain.Core.UserPerson;
import com.dat.ai_receptionist_web.domain.Security.User;
import com.dat.ai_receptionist_web.dto.Core.UserPersonDTO;
import com.dat.ai_receptionist_web.enums.Security.RelationshipType;
import com.dat.ai_receptionist_web.mapper.Core.UserPersonMapper;
import com.dat.ai_receptionist_web.repository.Core.PersonRepository;
import com.dat.ai_receptionist_web.repository.Core.UserPersonRepository;
import com.dat.ai_receptionist_web.repository.Security.UserRepository;
import com.dat.ai_receptionist_web.service.Notification.engine.NotificationEngine;
import com.dat.ai_receptionist_web.service.Security.AuthAccessStateCacheService;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class UserPersonServiceTest {
    @Test
    void listsAllLinksWhenPersonIdIsNotProvided() {
        UserPersonRepository repository = mock(UserPersonRepository.class);
        Pageable pageable = Pageable.ofSize(20);
        when(repository.findAllDetailed(pageable)).thenReturn(new PageImpl<>(List.of(), pageable, 0));

        UserPersonService service = service(repository);

        assertThat(service.list(pageable, null).getContent()).isEmpty();
        verify(repository).findAllDetailed(pageable);
    }

    @Test
    void listsOnlyTheRequestedPersonsLinksAndKeepsEmptyPagesEmpty() {
        UserPersonRepository repository = mock(UserPersonRepository.class);
        Pageable pageable = Pageable.ofSize(20);
        UUID personId = UUID.randomUUID();
        when(repository.findAllDetailedByPersonId(personId, pageable))
                .thenReturn(new PageImpl<>(List.of(), pageable, 0));

        UserPersonService service = service(repository);

        assertThat(service.list(pageable, personId).getContent()).isEmpty();
        verify(repository).findAllDetailedByPersonId(personId, pageable);
    }

    @Test
    void createEvictsUserSessionsAfterCommit() {
        UserPersonRepository repository = mock(UserPersonRepository.class);
        UserRepository userRepository = mock(UserRepository.class);
        PersonRepository personRepository = mock(PersonRepository.class);
        UserPersonMapper mapper = mock(UserPersonMapper.class);
        AuthAccessStateCacheService authCache = mock(AuthAccessStateCacheService.class);

        UUID userId = UUID.randomUUID();
        UUID personId = UUID.randomUUID();
        User user = User.builder().userId(userId).build();
        Person person = Person.builder().personId(personId).build();
        when(userRepository.findById(userId)).thenReturn(Optional.of(user));
        when(personRepository.findById(personId)).thenReturn(Optional.of(person));
        when(repository.save(any(UserPerson.class))).thenAnswer(inv -> inv.getArgument(0));
        when(mapper.toResponse(any(UserPerson.class))).thenReturn(mock(UserPersonDTO.Response.class));

        UserPersonService service = new UserPersonService(
                repository, mapper, userRepository, personRepository, mock(NotificationEngine.class));
        CacheInvalidator cacheInvalidator = mock(CacheInvalidator.class);
        ReflectionTestUtils.setField(service, "authAccessStateCacheService", authCache);
        ReflectionTestUtils.setField(service, "cacheInvalidator", cacheInvalidator);

        service.create(new UserPersonDTO.CreateRequest(userId, personId, RelationshipType.OWNER, true));

        verify(authCache).evictUserSessionsAfterCommit(userId);
        verify(cacheInvalidator).bumpCurrentTenantEpochAfterCommit(CacheDomain.ENROLLMENT, CacheDomain.SESSION);
    }

    @Test
    void updateEvictsOldAndNewUserSessionsAfterCommitWhenUserChanges() {
        UserPersonRepository repository = mock(UserPersonRepository.class);
        UserRepository userRepository = mock(UserRepository.class);
        PersonRepository personRepository = mock(PersonRepository.class);
        UserPersonMapper mapper = mock(UserPersonMapper.class);
        AuthAccessStateCacheService authCache = mock(AuthAccessStateCacheService.class);

        UUID linkId = UUID.randomUUID();
        UUID oldUserId = UUID.randomUUID();
        UUID newUserId = UUID.randomUUID();
        UUID personId = UUID.randomUUID();
        User oldUser = User.builder().userId(oldUserId).build();
        User newUser = User.builder().userId(newUserId).build();
        Person person = Person.builder().personId(personId).build();
        UserPerson existing = UserPerson.builder()
                .userPersonId(linkId)
                .user(oldUser)
                .person(person)
                .relationshipType(RelationshipType.OWNER)
                .active(true)
                .build();

        when(repository.findById(linkId)).thenReturn(Optional.of(existing));
        when(userRepository.findById(newUserId)).thenReturn(Optional.of(newUser));
        when(personRepository.findById(personId)).thenReturn(Optional.of(person));
        when(repository.save(any(UserPerson.class))).thenAnswer(inv -> inv.getArgument(0));
        when(mapper.toResponse(any(UserPerson.class))).thenReturn(mock(UserPersonDTO.Response.class));

        UserPersonService service = new UserPersonService(
                repository, mapper, userRepository, personRepository, mock(NotificationEngine.class));
        CacheInvalidator cacheInvalidator = mock(CacheInvalidator.class);
        ReflectionTestUtils.setField(service, "authAccessStateCacheService", authCache);
        ReflectionTestUtils.setField(service, "cacheInvalidator", cacheInvalidator);

        service.update(linkId, new UserPersonDTO.UpdateRequest(newUserId, personId, RelationshipType.GUARDIAN, true));

        verify(authCache).evictUserSessionsAfterCommit(oldUserId);
        verify(authCache).evictUserSessionsAfterCommit(newUserId);
        verify(cacheInvalidator).bumpCurrentTenantEpochAfterCommit(CacheDomain.ENROLLMENT, CacheDomain.SESSION);
    }

    @Test
    void deleteEvictsUserSessionsAfterCommit() {
        UserPersonRepository repository = mock(UserPersonRepository.class);
        AuthAccessStateCacheService authCache = mock(AuthAccessStateCacheService.class);

        UUID linkId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        User user = User.builder().userId(userId).build();
        UserPerson existing = UserPerson.builder()
                .userPersonId(linkId)
                .user(user)
                .active(true)
                .build();

        when(repository.findById(linkId)).thenReturn(Optional.of(existing));

        UserPersonService service = new UserPersonService(
                repository, mock(UserPersonMapper.class), mock(UserRepository.class),
                mock(PersonRepository.class), mock(NotificationEngine.class));
        CacheInvalidator cacheInvalidator = mock(CacheInvalidator.class);
        ReflectionTestUtils.setField(service, "authAccessStateCacheService", authCache);
        ReflectionTestUtils.setField(service, "cacheInvalidator", cacheInvalidator);

        service.delete(linkId);

        verify(authCache).evictUserSessionsAfterCommit(userId);
        verify(cacheInvalidator).bumpCurrentTenantEpochAfterCommit(CacheDomain.ENROLLMENT, CacheDomain.SESSION);
    }

    private static UserPersonService service(UserPersonRepository repository) {
        return new UserPersonService(
                repository,
                mock(UserPersonMapper.class),
                mock(UserRepository.class),
                mock(PersonRepository.class),
                mock(NotificationEngine.class)
        );
    }
}
