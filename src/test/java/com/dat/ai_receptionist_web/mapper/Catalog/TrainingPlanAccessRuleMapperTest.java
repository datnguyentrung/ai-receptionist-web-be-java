package com.dat.ai_receptionist_web.mapper.Catalog;

import com.dat.ai_receptionist_web.domain.Catalog.*;
import com.dat.ai_receptionist_web.enums.Catalog.*;
import com.dat.ai_receptionist_web.enums.Core.ScheduleLevel;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.mapstruct.factory.Mappers;
import org.springframework.test.util.ReflectionTestUtils;
import java.math.BigDecimal;
import java.util.UUID;
import static org.assertj.core.api.Assertions.assertThat;

class TrainingPlanAccessRuleMapperTest {
    @Test
    void listContainsPlanPricingAndCourseIdentityWithoutSchedulesOrRecursiveDetails() throws Exception {
        var mapper = Mappers.getMapper(TrainingPlanAccessRuleMapper.class);
        ReflectionTestUtils.setField(mapper, "trainingPlanMapper", Mappers.getMapper(TrainingPlanMapper.class));
        ReflectionTestUtils.setField(mapper, "courseMapper", Mappers.getMapper(CourseMapper.class));
        var plan = new TrainingPlan();
        plan.setTrainingPlanId(UUID.randomUUID());
        plan.setName("Standard plan");
        plan.setLevel(ScheduleLevel.BASIC);
        plan.setStatus(TrainingPlanStatus.ACTIVE);
        plan.setDurationMonths(3);
        plan.setIncludedSessionCount(24);
        plan.setBasePrice(new BigDecimal("1800000"));
        plan.setFinalPrice(new BigDecimal("1650000"));
        var course = new Course();
        course.setCourseId(UUID.randomUUID());
        course.setName("Van Quan");
        var rule = new TrainingPlanAccessRule();
        rule.setTrainingPlanAccessRuleId(UUID.randomUUID());
        rule.setTrainingPlan(plan);
        rule.setTargetCourse(course);
        rule.setSessionType(SessionType.STANDARD);

        var dto = mapper.toSimpleResponse(rule);
        assertThat(dto.trainingPlan().finalPrice()).isEqualByComparingTo("1650000");
        assertThat(dto.trainingPlan().durationMonths()).isEqualTo(3);
        assertThat(dto.targetCourse().courseId()).isEqualTo(course.getCourseId());
        assertThat(dto.trainingPlanId()).isEqualTo(plan.getTrainingPlanId());
        String json = new ObjectMapper().writeValueAsString(dto);
        assertThat(json).contains("trainingPlan", "targetCourse", "Van Quan")
                .doesNotContain("courseSchedules", "accessRules", "requirements", "addons");
    }
}
