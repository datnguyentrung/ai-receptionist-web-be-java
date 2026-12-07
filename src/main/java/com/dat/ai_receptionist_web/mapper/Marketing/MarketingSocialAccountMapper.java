package com.dat.ai_receptionist_web.mapper.Marketing;
import com.dat.ai_receptionist_web.domain.Marketing.MarketingSocialAccount;
import com.dat.ai_receptionist_web.dto.Marketing.MarketingSocialAccountDTO;
import org.mapstruct.*;
@Mapper(componentModel="spring")
public interface MarketingSocialAccountMapper {
    @Mapping(target="hasToken", expression="java(entity.getAccessTokenEncrypted() != null)")
    MarketingSocialAccountDTO.Response toResponse(MarketingSocialAccount entity);
}
