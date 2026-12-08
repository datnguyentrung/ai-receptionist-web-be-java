package com.dat.ai_receptionist_web.mapper.Marketing;

import com.dat.ai_receptionist_web.domain.Marketing.MarketingTeamMember;
import com.dat.ai_receptionist_web.dto.Marketing.MarketingTeamMemberDTO;
import org.mapstruct.*;
@Mapper(componentModel="spring")
public interface MarketingTeamMemberMapper {
    @Mapping(target="marketingTeamId",source="marketingTeam.marketingTeamId")
    @Mapping(target="userId",source="user.userId")
    @Mapping(target="personId",source="person.personId")
    @Mapping(target="fullName",source="person.fullName")
    MarketingTeamMemberDTO.Response toResponse(MarketingTeamMember entity);
}
