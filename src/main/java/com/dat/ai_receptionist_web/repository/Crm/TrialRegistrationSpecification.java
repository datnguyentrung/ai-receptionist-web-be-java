package com.dat.ai_receptionist_web.repository.Crm;

import com.dat.ai_receptionist_web.domain.Crm.Lead;
import com.dat.ai_receptionist_web.domain.Crm.TrialRegistration;
import com.dat.ai_receptionist_web.domain.Training.ClassSession;
import com.dat.ai_receptionist_web.dto.Crm.TrialRegistrationDTO;
import jakarta.persistence.criteria.Join;
import jakarta.persistence.criteria.JoinType;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.jpa.domain.Specification;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public final class TrialRegistrationSpecification {
    private TrialRegistrationSpecification() {
    }

    public static Specification<TrialRegistration> withFilter(
            UUID tenantId,
            TrialRegistrationDTO.ListFilter filter
    ) {
        return (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.equal(root.get("tenantId"), tenantId));

            if (filter == null) {
                return cb.and(predicates.toArray(Predicate[]::new));
            }

            boolean requiresSession = filter.fromDate() != null
                    || filter.toDate() != null
                    || filter.courseId() != null
                    || (filter.branchIds() != null && !filter.branchIds().isEmpty())
                    || (filter.shifts() != null && !filter.shifts().isEmpty())
                    || (filter.weekdays() != null && !filter.weekdays().isEmpty())
                    || (filter.scheduleLevels() != null && !filter.scheduleLevels().isEmpty())
                    || (filter.locations() != null && !filter.locations().isEmpty());

            Join<TrialRegistration, ClassSession> sessionJoin = requiresSession
                    ? root.join("classSession", JoinType.INNER)
                    : null;

            if (filter.search() != null && !filter.search().isBlank()) {
                Join<TrialRegistration, Lead> leadJoin = root.join("lead", JoinType.INNER);
                String pattern = "%" + filter.search().trim().toLowerCase() + "%";
                predicates.add(cb.or(
                        cb.like(cb.lower(leadJoin.get("fullName")), pattern),
                        cb.like(cb.lower(leadJoin.get("phoneNumber")), pattern)
                ));
            }

            if (filter.status() != null) {
                predicates.add(cb.equal(root.get("status"), filter.status()));
            }
            if (filter.leadId() != null) {
                predicates.add(cb.equal(root.get("lead").get("leadId"), filter.leadId()));
            }
            if (sessionJoin != null) {
                if (filter.fromDate() != null) {
                    predicates.add(cb.greaterThanOrEqualTo(sessionJoin.get("sessionDate"), filter.fromDate()));
                }
                if (filter.toDate() != null) {
                    predicates.add(cb.lessThanOrEqualTo(sessionJoin.get("sessionDate"), filter.toDate()));
                }
                if (filter.courseId() != null) {
                    predicates.add(cb.equal(sessionJoin.get("course").get("courseId"), filter.courseId()));
                }
                if (filter.branchIds() != null && !filter.branchIds().isEmpty()) {
                    predicates.add(sessionJoin.get("scheduleSnapshot").get("branchId").in(filter.branchIds()));
                }
                if (filter.shifts() != null && !filter.shifts().isEmpty()) {
                    predicates.add(sessionJoin.get("scheduleSnapshot").get("sessionType").in(filter.shifts()));
                }
                if (filter.weekdays() != null && !filter.weekdays().isEmpty()) {
                    predicates.add(sessionJoin.get("scheduleSnapshot").get("weekday").in(filter.weekdays()));
                }
                if (filter.scheduleLevels() != null && !filter.scheduleLevels().isEmpty()) {
                    predicates.add(sessionJoin.get("scheduleSnapshot").get("level").in(filter.scheduleLevels()));
                }
                if (filter.locations() != null && !filter.locations().isEmpty()) {
                    predicates.add(sessionJoin.get("scheduleSnapshot").get("location").in(filter.locations()));
                }
            }

            return cb.and(predicates.toArray(Predicate[]::new));
        };
    }
}
