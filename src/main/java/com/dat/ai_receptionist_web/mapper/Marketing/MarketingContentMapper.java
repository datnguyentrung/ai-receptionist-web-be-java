package com.dat.ai_receptionist_web.mapper.Marketing;

import com.dat.ai_receptionist_web.domain.Marketing.MarketingContent;
import com.dat.ai_receptionist_web.dto.Marketing.MarketingContentDTO;
import org.mapstruct.*;
@Mapper(componentModel="spring")
public interface MarketingContentMapper {
    @Mapping(target="marketingTeamId",source="marketingTeam.marketingTeamId")
    @Mapping(target="marketingSocialAccountId", source="marketingSocialAccount.marketingSocialAccountId")
    @Mapping(target="primaryUserId",source="primaryUser.userId")
    MarketingContentDTO.Response toResponse(MarketingContent entity);
}
