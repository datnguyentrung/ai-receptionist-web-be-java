package com.dat.ai_receptionist_web.mapper.Marketing;

import com.dat.ai_receptionist_web.domain.Marketing.MarketingContentContributor;
import com.dat.ai_receptionist_web.dto.Marketing.MarketingContentContributorDTO;
import org.mapstruct.*;
@Mapper(componentModel="spring")
public interface MarketingContentContributorMapper {
    @Mapping(target="marketingContentId",source="marketingContent.marketingContentId")
    @Mapping(target="userId",source="user.userId")
    @Mapping(target="personId",source="person.personId")
    @Mapping(target="fullName",source="person.fullName")
    MarketingContentContributorDTO.Response toResponse(MarketingContentContributor entity);
}
