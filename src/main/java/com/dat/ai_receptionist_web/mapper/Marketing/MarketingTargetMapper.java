package com.dat.ai_receptionist_web.mapper.Marketing;

import com.dat.ai_receptionist_web.domain.Marketing.MarketingTarget;
import com.dat.ai_receptionist_web.dto.Marketing.MarketingTargetDTO;
import org.mapstruct.*;
@Mapper(componentModel="spring")
public interface MarketingTargetMapper {
    @Mapping(target="marketingTeamId",source="marketingTeam.marketingTeamId")
    @Mapping(target="userId",source="user.userId")
    MarketingTargetDTO.Response toResponse(MarketingTarget entity);
}
