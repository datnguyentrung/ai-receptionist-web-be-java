package com.dat.ai_receptionist_web.mapper.Marketing;

import com.dat.ai_receptionist_web.domain.Marketing.MarketingReferralEvent;
import com.dat.ai_receptionist_web.dto.Marketing.MarketingReferralEventDTO;
import org.mapstruct.*;
@Mapper(componentModel="spring")
public interface MarketingReferralEventMapper {
    @Mapping(target="referrerUserId",source="referrerUser.userId")
    @Mapping(target="marketingTeamId",source="marketingTeam.marketingTeamId")
    @Mapping(target="leadId", source="lead.leadId")
    MarketingReferralEventDTO.Response toResponse(MarketingReferralEvent entity);
}
