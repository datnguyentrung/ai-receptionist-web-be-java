package com.dat.ai_receptionist_web.service.SocialPlatform;
import com.dat.ai_receptionist_web.service.Marketing.MarketingMetricProvider.Failure;
import com.fasterxml.jackson.databind.JsonNode;
import java.time.*;
import java.time.format.DateTimeFormatter;
public final class PlatformSupport {
    private PlatformSupport() {}
    public static String id(String id) {
        if(id==null||!id.matches("[A-Za-z0-9_-]{1,255}"))throw new Failure("INVALID_POST_ID",null,false);
        return id;
    }
    public static String title(String value) {
        if(value==null)return null;
        value=value.strip();
        int limit=com.dat.ai_receptionist_web.dto.Marketing.MarketingContentDTO.TITLE_MAX_LENGTH;
        if(value.length()<=limit)return value;
        int end=Character.isHighSurrogate(value.charAt(limit-1))?limit-1:limit;
        return value.substring(0,end);
    }
    public static LocalDateTime date(String value) {
        if(value==null)return null;
        try { return OffsetDateTime.parse(value).atZoneSameInstant(ZoneId.systemDefault()).toLocalDateTime(); }
        catch(Exception e) {
            try { return OffsetDateTime.parse(value,DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ssZ")).atZoneSameInstant(ZoneId.systemDefault()).toLocalDateTime(); }
            catch(Exception invalid) { throw new Failure("INVALID_PROVIDER_DATE",null,false); }
        }
    }
    public static Long metric(JsonNode node,String field) { return SocialPlatformHttpClient.metric(node,field); }
}
