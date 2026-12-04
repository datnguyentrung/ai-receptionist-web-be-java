package com.dat.ai_receptionist_web.mapper.Finance;
import com.dat.ai_receptionist_web.domain.Finance.CoursePurchase;
import com.dat.ai_receptionist_web.dto.Finance.CoursePurchaseDTO;
import com.dat.ai_receptionist_web.dto.Catalog.CourseDTO;
import com.dat.ai_receptionist_web.repository.Finance.CoursePurchaseRepository.HistoryRow;
import com.dat.ai_receptionist_web.mapper.Core.PersonMapper;
import org.mapstruct.*;
@Mapper(componentModel = "spring", uses = PersonMapper.class)
public interface CoursePurchaseMapper {
    @Mapping(target = "debitTransactionId", source = "debitTransaction.walletTransactionId")
    @Mapping(target = "trainingPlanId", source = "trainingPlan.trainingPlanId")
    CoursePurchaseDTO.Response toResponse(CoursePurchase entity);
    @Mapping(target = "debitTransactionId", source = "debitTransaction.walletTransactionId")
    @Mapping(target = "trainingPlanId", source = "trainingPlan.trainingPlanId")
    CoursePurchaseDTO.SimpleResponse toSimpleResponse(CoursePurchase entity);
    @BeanMapping(ignoreByDefault = true)
    @Mapping(target = "studentPerson", ignore = true)
    @Mapping(target = "trainingPlan", ignore = true)
    @Mapping(target = "debitTransaction", ignore = true)
    void updateEntity(CoursePurchaseDTO.UpdateRequest request, @MappingTarget CoursePurchase entity);
    @Mapping(target = "trainingPlanName", expression = "java(trainingPlanName(row))")
    CoursePurchaseDTO.BriefResponse toBriefResponse(HistoryRow row);
    @Mapping(target = "name", source = "courseName")
    CourseDTO.BriefResponse toCourseBrief(HistoryRow row);
    /** Display label from current plan data; not a purchase-time snapshot. */
    default String trainingPlanName(HistoryRow row) {
        String level = switch (row.getTrainingPlanLevel()) {
            case BASIC -> "Cơ bản";
            case ADVANCED -> "Nâng cao";
            case EXPERT -> "Chuyên sâu";
        };
        return level + " - " + row.getDurationMonths() + " tháng";
    }
}
