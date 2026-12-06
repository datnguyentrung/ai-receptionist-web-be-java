package com.dat.ai_receptionist_web.service.Security.access;

import com.dat.ai_receptionist_web.domain.Core.Person;
import com.dat.ai_receptionist_web.domain.Core.UserPerson;
import com.dat.ai_receptionist_web.enums.Security.RelationshipType;
import com.dat.ai_receptionist_web.repository.Core.UserPersonRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class CurrentAccessContextResolverTest {
    @Mock UserPersonRepository userPersonRepository;
    @InjectMocks CurrentAccessContextResolver resolver;

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
        RequestContextHolder.resetRequestAttributes();
    }

    @Test
    void reusesVerifiedAccessStateFromRequestWithoutDatabaseQuery() {
        UUID userId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        UUID tenantId = UUID.randomUUID();
        UUID userPersonId = UUID.randomUUID();
        UUID personId = UUID.randomUUID();

        setJwtContext(userId, userPersonId);
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setAttribute(
                VerifiedAccessState.REQUEST_ATTRIBUTE,
                new VerifiedAccessState(userId, sessionId, tenantId, userPersonId, personId, "OWNER")
        );
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));

        AccessContext context = resolver.current();

        assertThat(context.userId()).isEqualTo(userId);
        assertThat(context.activeUserPersonId()).isEqualTo(userPersonId);
        assertThat(context.activePersonId()).isEqualTo(personId);
        assertThat(context.relationshipType()).isEqualTo(RelationshipType.OWNER);
        assertThat(context.roleCodes()).containsExactly("MANAGER");
        assertThat(context.permissionCodes()).containsExactly("COURSE_READ");
        verifyNoInteractions(userPersonRepository);
    }

    @Test
    void fallsBackToDatabaseWhenRequestAttributeIsMissing() {
        UUID userId = UUID.randomUUID();
        UUID userPersonId = UUID.randomUUID();
        UUID personId = UUID.randomUUID();

        setJwtContext(userId, userPersonId);
        Person person = Person.builder().personId(personId).build();
        UserPerson userPerson = UserPerson.builder()
                .userPersonId(userPersonId)
                .person(person)
                .relationshipType(RelationshipType.GUARDIAN)
                .build();
        when(userPersonRepository.findByUserPersonIdAndUser_UserIdAndActiveTrue(userPersonId, userId))
                .thenReturn(Optional.of(userPerson));

        AccessContext context = resolver.current();

        assertThat(context.activePersonId()).isEqualTo(personId);
        assertThat(context.relationshipType()).isEqualTo(RelationshipType.GUARDIAN);
        verify(userPersonRepository, times(1))
                .findByUserPersonIdAndUser_UserIdAndActiveTrue(userPersonId, userId);
    }

    private void setJwtContext(UUID userId, UUID activeUserPersonId) {
        Instant now = Instant.now();
        Jwt jwt = Jwt.withTokenValue("token")
                .header("alg", "none")
                .subject(userId.toString())
                .issuedAt(now)
                .expiresAt(now.plusSeconds(60))
                .claim("activeUserPersonId", activeUserPersonId.toString())
                .claim("roles", List.of("MANAGER"))
                .claim("permissions", List.of("COURSE_READ"))
                .build();
        SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(jwt));
    }
}
