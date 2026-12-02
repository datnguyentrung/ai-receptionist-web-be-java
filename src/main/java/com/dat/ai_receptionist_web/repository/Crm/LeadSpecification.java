package com.dat.ai_receptionist_web.repository.Crm;

import com.dat.ai_receptionist_web.domain.Crm.Lead;
import com.dat.ai_receptionist_web.dto.Crm.LeadDTO;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.jpa.domain.Specification;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public final class LeadSpecification {
    private LeadSpecification() {
    }

    public static Specification<Lead> withFilter(UUID tenantId, LeadDTO.ListFilter filter) {
        return (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.equal(root.get("tenantId"), tenantId));

            if (filter != null) {
                if (filter.search() != null && !filter.search().isBlank()) {
                    String pattern = "%" + filter.search().trim().toLowerCase() + "%";
                    predicates.add(cb.or(
                            cb.like(cb.lower(root.get("fullName")), pattern),
                            cb.like(cb.lower(root.get("phoneNumber")), pattern)
                    ));
                }
                if (filter.status() != null) {
                    predicates.add(cb.equal(root.get("status"), filter.status()));
                }
                if (filter.acquisitionSource() != null) {
                    predicates.add(cb.equal(root.get("acquisitionSource"), filter.acquisitionSource()));
                }
            }

            return cb.and(predicates.toArray(Predicate[]::new));
        };
    }
}
