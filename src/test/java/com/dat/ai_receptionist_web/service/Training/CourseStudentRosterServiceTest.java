package com.dat.ai_receptionist_web.service.Training;

import com.dat.ai_receptionist_web.repository.Training.StudentEnrollmentRepository;
import com.dat.ai_receptionist_web.service.Core.PersonFaceImageUrlResolver;
import com.dat.ai_receptionist_web.service.Security.access.AccessContext;
import com.dat.ai_receptionist_web.service.Security.access.CurrentAccessContextResolver;
import com.dat.ai_receptionist_web.service.Training.access.StudentEnrollmentAccessPolicy;
import com.dat.ai_receptionist_web.service.Training.access.TrainingAccessScope;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.*;
import org.mockito.junit.jupiter.MockitoExtension;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

@ExtendWith(MockitoExtension.class)
class CourseStudentRosterServiceTest {
    @Mock StudentEnrollmentRepository repository;
    @Mock PersonFaceImageUrlResolver faceImageUrlResolver;
    @Mock CurrentAccessContextResolver contextResolver;
    @Mock StudentEnrollmentAccessPolicy accessPolicy;
    @InjectMocks StudentEnrollmentService service;

    @Test
    void returnsOnlyBriefPersonsWithUsableAvatarUrlsInOneRosterRead() {
        UUID courseId = UUID.randomUUID();
        var context = new AccessContext(UUID.randomUUID(), null, UUID.randomUUID(), null, Set.of(), Set.of());
        when(contextResolver.current()).thenReturn(context);
        when(accessPolicy.resolveReadScope(context)).thenReturn(new TrainingAccessScope(true, false, false, false, false));
        var person = mock(StudentEnrollmentRepository.CourseStudentBrief.class);
        UUID personId = UUID.randomUUID();
        when(person.getPersonId()).thenReturn(personId);
        when(person.getFullName()).thenReturn("Student A");
        when(person.getPersonCode()).thenReturn("HV-01");
        when(person.getFaceImagePath()).thenReturn("avatars/student.jpg");
        when(faceImageUrlResolver.resolve(personId, "avatars/student.jpg")).thenReturn("https://example.com/signed-avatar");
        when(repository.findAccessibleStudentPersonsByCourseId(eq(courseId), any(), eq(context.userId()),
                eq(context.activePersonId()), eq(true), eq(false), eq(false), eq(false))).thenReturn(List.of(person));

        var result = service.getStudentPersonsByCourseId(courseId);

        assertThat(result).hasSize(1);
        assertThat(result.getFirst().personId()).isEqualTo(personId);
        assertThat(result.getFirst().faceImagePath()).isEqualTo("https://example.com/signed-avatar");
        ArgumentCaptor<LocalDate> date = ArgumentCaptor.forClass(LocalDate.class);
        verify(repository).findAccessibleStudentPersonsByCourseId(eq(courseId), date.capture(), eq(context.userId()),
                eq(context.activePersonId()), eq(true), eq(false), eq(false), eq(false));
        assertThat(date.getValue()).isEqualTo(LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh")));
        verifyNoMoreInteractions(repository);
    }

    @Test
    void preservesRestrictedScopeAndReturnsAnEmptyRosterWithoutExtraReads() {
        UUID courseId = UUID.randomUUID();
        var context = new AccessContext(UUID.randomUUID(), null, UUID.randomUUID(), null, Set.of(), Set.of());
        when(contextResolver.current()).thenReturn(context);
        when(accessPolicy.resolveReadScope(context)).thenReturn(new TrainingAccessScope(false, true, true, false, false));
        when(repository.findAccessibleStudentPersonsByCourseId(eq(courseId), any(), eq(context.userId()),
                eq(context.activePersonId()), eq(false), eq(true), eq(true), eq(false))).thenReturn(List.of());

        assertThat(service.getStudentPersonsByCourseId(courseId)).isEmpty();
        verify(repository).findAccessibleStudentPersonsByCourseId(eq(courseId), any(), eq(context.userId()),
                eq(context.activePersonId()), eq(false), eq(true), eq(true), eq(false));
        verifyNoMoreInteractions(repository);
        verifyNoInteractions(faceImageUrlResolver);
    }
}
