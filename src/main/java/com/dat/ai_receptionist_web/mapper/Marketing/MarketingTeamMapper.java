package com.dat.ai_receptionist_web.mapper.Marketing;

import com.dat.ai_receptionist_web.domain.Marketing.MarketingTeam;
import com.dat.ai_receptionist_web.dto.Marketing.MarketingTeamDTO;
import org.mapstruct.*;
@Mapper(componentModel="spring")
public interface MarketingTeamMapper {
    @Mapping(target="capabilities", ignore=true)
    MarketingTeamDTO.Response toResponse(MarketingTeam entity);
}
