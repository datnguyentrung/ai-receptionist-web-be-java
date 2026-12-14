package com.dat.ai_receptionist_web.mapper.Training;

import com.dat.ai_receptionist_web.domain.Training.ClassSession;
import com.dat.ai_receptionist_web.dto.Core.PersonDTO;
import com.dat.ai_receptionist_web.mapper.Core.PersonMapper;
import com.dat.ai_receptionist_web.repository.Training.CourseStaffAssignmentRepository;
import lombok.RequiredArgsConstructor;
import org.mapstruct.Named;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.Set;

@Component
@RequiredArgsConstructor
public class ClassSessionPrimaryCoachResolver {
    private final CourseStaffAssignmentRepository assignmentRepository;
    private final PersonMapper personMapper;

    @Named("classSessionPrimaryCoach")
    @Transactional(readOnly = true)
    public PersonDTO.SimpleResponse resolve(ClassSession session) {
        if (session == null || session.getCourse() == null
                || session.getCourse().getCourseId() == null || session.getSessionDate() == null) {
            return null;
        }
        return assignmentRepository.findEffectivePrimaryCoachAssignmentsForCourseIdsBetween(
                        Set.of(session.getCourse().getCourseId()),
                        session.getSessionDate(), session.getSessionDate()).stream()
                .findFirst()
                .map(assignment -> personMapper.toSimpleResponse(assignment.getStaffPerson()))
                .orElse(null);
    }
}
