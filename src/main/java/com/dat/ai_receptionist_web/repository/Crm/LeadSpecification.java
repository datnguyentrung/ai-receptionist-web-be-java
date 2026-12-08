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
                if (filter.intakeChannel() != null) predicates.add(cb.equal(root.get("intakeChannel"),filter.intakeChannel()));
                if (filter.tbotAssisted() != null) {
                    var linked=query.subquery(Integer.class);
                    var leadEvent=linked.from(com.dat.ai_receptionist_web.domain.Marketing.MarketingReferralEvent.class);
                    var chats=linked.subquery(Integer.class);
                    var chat=chats.from(com.dat.ai_receptionist_web.domain.Marketing.MarketingReferralEvent.class);
                    chats.select(cb.literal(1)).where(
                        cb.equal(chat.get("tenantId"),tenantId),
                        cb.equal(chat.get("visitId"),leadEvent.get("visitId")),
                        cb.equal(chat.get("visitorId"),leadEvent.get("visitorId")),
                        cb.equal(chat.get("eventType"),com.dat.ai_receptionist_web.enums.Marketing.MarketingReferralEventType.CHAT_STARTED));
                    linked.select(cb.literal(1)).where(
                        cb.equal(leadEvent.get("tenantId"),tenantId),
                        cb.equal(leadEvent.get("lead").get("leadId"),root.get("leadId")),
                        cb.equal(leadEvent.get("eventType"),com.dat.ai_receptionist_web.enums.Marketing.MarketingReferralEventType.LEAD_CREATED),
                        cb.exists(chats));
                    var assisted=cb.or(cb.and(cb.isNotNull(root.get("intakeChannel")),
                        cb.equal(root.get("intakeChannel"),com.dat.ai_receptionist_web.enums.Crm.LeadIntakeChannel.TBOT)),cb.exists(linked));
                    predicates.add(filter.tbotAssisted()?assisted:cb.not(assisted));
                }
            }

            return cb.and(predicates.toArray(Predicate[]::new));
        };
    }
}
