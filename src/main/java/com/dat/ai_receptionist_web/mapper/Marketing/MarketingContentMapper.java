package com.dat.ai_receptionist_web.mapper.Marketing;

import com.dat.ai_receptionist_web.domain.Marketing.MarketingContent;
import com.dat.ai_receptionist_web.dto.Marketing.MarketingContentDTO;
import org.mapstruct.*;
@Mapper(componentModel="spring")
public abstract class MarketingContentMapper {
    @org.springframework.beans.factory.annotation.Autowired
    protected com.dat.ai_receptionist_web.service.Marketing.MarketingManualSyncPolicy manualSync;
    @Mapping(target="marketingTeamId",source="marketingTeam.marketingTeamId")
    @Mapping(target="marketingSocialAccountId", source="marketingSocialAccount.marketingSocialAccountId")
    @Mapping(target="primaryUserId",source="primaryUser.userId")
    @Mapping(target="primaryPersonId",source="primaryPerson.personId")
    @Mapping(target="primaryPersonName",source="primaryPerson.fullName")
    @Mapping(target="nextManualSyncAt",expression="java(manualSync.nextAllowedAt(entity))")
    @Mapping(target="serverTime",expression="java(manualSync.now())")
    @Mapping(target="capabilities",ignore=true)
    public abstract MarketingContentDTO.Response toResponse(MarketingContent entity);
}
