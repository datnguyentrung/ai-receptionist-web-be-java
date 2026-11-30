package com.dat.ai_receptionist_web.mapper.Marketing;

import com.dat.ai_receptionist_web.domain.Marketing.MarketingContentMetricSnapshot;
import com.dat.ai_receptionist_web.dto.Marketing.MarketingContentMetricSnapshotDTO;
import org.mapstruct.*;
@Mapper(componentModel="spring")
public interface MarketingContentMetricSnapshotMapper {
    MarketingContentMetricSnapshotDTO.Response toResponse(MarketingContentMetricSnapshot entity);
}
