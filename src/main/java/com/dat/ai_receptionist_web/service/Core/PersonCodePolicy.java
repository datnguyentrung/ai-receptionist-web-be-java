package com.dat.ai_receptionist_web.service.Core;

import com.dat.ai_receptionist_web.domain.Core.Person;
import com.dat.ai_receptionist_web.enums.Core.PersonKind;
import com.dat.ai_receptionist_web.error.ApiException;
import com.dat.ai_receptionist_web.error.code.CoreErrorCode;
import org.springframework.stereotype.Component;

import java.util.Locale;

/**
 * Validates the VQ_ code namespace and derives person kind.
 * Any non-STUDENT position (or unassigned position) is treated as SYSTEM_EMPLOYEE;
 * authorization is enforced strictly via permissions.
 */
@Component
public class PersonCodePolicy {
    private static final String STUDENT_POSITION_CODE = "STUDENT";

    public PersonKind classify(Person person) {
        if (person == null) {
            throw violation();
        }
        if (person.getPosition() == null
                || person.getPosition().getCode() == null
                || person.getPosition().getCode().isBlank()) {
            throw new ApiException(CoreErrorCode.PERSON_POSITION_REQUIRED);
        }
        if (STUDENT_POSITION_CODE.equalsIgnoreCase(person.getPosition().getCode().trim())) {
            return PersonKind.STUDENT;
        }
        return PersonKind.SYSTEM_EMPLOYEE;
    }

    public void validateFormat(String personCode) {
        if (personCode == null || personCode.isBlank()) {
            throw violation();
        }
        String code = personCode.trim().toUpperCase(Locale.ROOT);
        if (!code.startsWith("VQ_")) {
            throw violation();
        }
    }

    public void requireStudent(Person person) {
        requireKind(person, PersonKind.STUDENT);
    }

    public void requireSystemEmployee(Person person) {
        requireKind(person, PersonKind.SYSTEM_EMPLOYEE);
    }

    private void requireKind(Person person, PersonKind expected) {
        if (classify(person) != expected) {
            throw violation();
        }
    }

    private ApiException violation() {
        return new ApiException(CoreErrorCode.PERSON_CODE_POLICY_VIOLATION);
    }
}
