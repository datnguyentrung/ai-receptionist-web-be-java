package com.dat.ai_receptionist_web.service.Training;

import com.dat.ai_receptionist_web.domain.Catalog.Course;
import com.dat.ai_receptionist_web.domain.Core.Person;
import com.dat.ai_receptionist_web.domain.Training.ClassSession;
import com.dat.ai_receptionist_web.domain.Training.CourseStaffAssignment;
import com.dat.ai_receptionist_web.dto.Core.PersonDTO;
import com.dat.ai_receptionist_web.dto.Training.ClassSessionDTO;
import com.dat.ai_receptionist_web.mapper.Catalog.CourseMapper;
import com.dat.ai_receptionist_web.mapper.Core.PersonMapper;
import com.dat.ai_receptionist_web.mapper.Training.ClassSessionMapper;
import com.dat.ai_receptionist_web.mapper.Training.ClassSessionPrimaryCoachResolver;
import com.dat.ai_receptionist_web.repository.Training.CourseStaffAssignmentRepository;
import org.junit.jupiter.api.Test;
import org.mapstruct.factory.Mappers;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class ClassSessionPrimaryCoachMappingTest {
    private final CourseStaffAssignmentRepository repository = mock(CourseStaffAssignmentRepository.class);
    private final PersonMapper personMapper = mock(PersonMapper.class);
    private final ClassSessionPrimaryCoachResolver resolver = new ClassSessionPrimaryCoachResolver(repository, personMapper);

    private ClassSessionMapper mapper() {
        ClassSessionMapper mapper = Mappers.getMapper(ClassSessionMapper.class);
        ReflectionTestUtils.setField(mapper, "courseMapper", mock(CourseMapper.class));
        ReflectionTestUtils.setField(mapper, "classSessionPrimaryCoachResolver", resolver);
        return mapper;
    }

    @Test
    void responseResolvesCoachOnSessionDateAndPreservesItWithLearningProgress() {
        Course course = new Course();
        course.setCourseId(UUID.randomUUID());
        LocalDate date = LocalDate.of(2026, 9, 30);
        ClassSession session = ClassSession.builder().course(course).sessionDate(date).build();
        Person coach = new Person();
        CourseStaffAssignment assignment = new CourseStaffAssignment();
        assignment.setStaffPerson(coach);
        PersonDTO.SimpleResponse coachResponse = mock(PersonDTO.SimpleResponse.class);
        when(repository.findEffectivePrimaryCoachAssignmentsForCourseIdsBetween(Set.of(course.getCourseId()), date, date))
                .thenReturn(List.of(assignment));
        when(personMapper.toSimpleResponse(coach)).thenReturn(coachResponse);
        ClassSessionDTO.LearningProgress progress = new ClassSessionDTO.LearningProgress(1, 2, 3, 4, 5, 6, 21);

        ClassSessionDTO.Response response = mapper().toResponse(session, progress);

        assertThat(response.primaryCoach()).isSameAs(coachResponse);
        assertThat(response.learningProgress()).isSameAs(progress);
        verify(repository).findEffectivePrimaryCoachAssignmentsForCourseIdsBetween(Set.of(course.getCourseId()), date, date);
    }

    @Test
    void responseHasNoCoachWhenNoEffectiveAssignmentExists() {
        Course course = new Course();
        course.setCourseId(UUID.randomUUID());
        ClassSession session = ClassSession.builder().course(course).sessionDate(LocalDate.of(2026, 9, 30)).build();

        assertThat(mapper().toResponse(session).primaryCoach()).isNull();
        verifyNoInteractions(personMapper);
    }

    @Test
    void absentSessionDoesNotQueryAssignments() {
        assertThat(resolver.resolve(null)).isNull();
        verifyNoInteractions(repository, personMapper);
    }
}
