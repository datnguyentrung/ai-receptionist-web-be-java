package com.dat.ai_receptionist_web.service.Marketing;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.*;
import static com.dat.ai_receptionist_web.service.Marketing.MarketingAccessService.invalid;
/** Domain-separated HMAC capability. It is never an access token. */
@Component
public class MarketingReferralTokenService {
    private final byte[] key;
    public MarketingReferralTokenService(@Value("${jwt.base64-secret}") String secret) {
        key=Base64.getDecoder().decode(secret);
    }
    public record Journey(UUID tenant,UUID visitor,UUID visit,long expires,UUID referrer,UUID team) {
        public Journey(UUID tenant,UUID visitor,UUID visit,long expires) {
            this(tenant,visitor,visit,expires,null,null);
        }
    }
    public String issue(Journey j) {
        String body="marketing-referral-v1|"+j.tenant()+"|"+j.visitor()+"|"+j.visit()+"|"+j.expires()+"|"+(j.referrer()==null?"-":j.referrer()) +
        "|"+(j.team()==null?"-":j.team());
        String payload=Base64.getUrlEncoder().withoutPadding().encodeToString(body.getBytes(StandardCharsets.UTF_8));
        return payload+"."+Base64.getUrlEncoder().withoutPadding().encodeToString(mac(payload));
    }
    public Journey verify(String token) {
        try {
            if(token==null||token.length()>2048)throw invalid("Invalid journey capability");
            String[] parts=token.split(java.util.regex.Pattern.quote("."));
            if(parts.length!=2||!MessageDigest.isEqual(mac(parts[0]),Base64.getUrlDecoder().decode(parts[1])))throw invalid("Invalid journey signature");
            String[] v=new String(Base64.getUrlDecoder().decode(parts[0]),StandardCharsets.UTF_8).split(java.util.regex.Pattern.quote("|"));
            if(v.length!=7||!v[0].equals("marketing-referral-v1"))throw invalid("Invalid journey type");
            var j=new Journey(UUID.fromString(v[1]),UUID.fromString(v[2]),UUID.fromString(v[3]),Long.parseLong(v[4]),v[5].equals("-")?null:UUID.fromString(v[5]),
            v[6].equals("-")?null:UUID.fromString(v[6]));
            if(j.expires()<Instant.now().getEpochSecond())throw invalid("Expired journey");
            return j;
        }
        catch(IllegalArgumentException e) {
            throw invalid("Invalid journey capability");
        }
    }
    public record Visitor(UUID tenant,UUID visitor,long expires) {
    }
    public String issueVisitor(Visitor v) {
        String payload=Base64.getUrlEncoder().withoutPadding().encodeToString(("marketing-visitor-v1|"+v.tenant()+"|"+v.visitor() +
        "|"+v.expires()).getBytes(StandardCharsets.UTF_8));
        return payload+"."+Base64.getUrlEncoder().withoutPadding().encodeToString(mac(payload));
    }
    public Visitor verifyVisitor(String token) {
        try {
            if(token==null||token.length()>2048)throw invalid("Invalid visitor capability");
            var parts=token.split(java.util.regex.Pattern.quote("."));
            if(parts.length!=2||!MessageDigest.isEqual(mac(parts[0]),Base64.getUrlDecoder().decode(parts[1])))throw invalid("Invalid visitor signature");
            var v=new String(Base64.getUrlDecoder().decode(parts[0]),StandardCharsets.UTF_8).split(java.util.regex.Pattern.quote("|"));
            if(v.length!=4||!v[0].equals("marketing-visitor-v1"))throw invalid("Invalid visitor type");
            var result=new Visitor(UUID.fromString(v[1]),UUID.fromString(v[2]),Long.parseLong(v[3]));
            if(result.expires()<Instant.now().getEpochSecond())throw invalid("Expired visitor");
            return result;
        }
        catch(IllegalArgumentException e) {
            throw invalid("Invalid visitor capability");
        }
    }
    private byte[] mac(String value) {
        try {
            var mac=Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key,"HmacSHA256"));
            return mac.doFinal(value.getBytes(StandardCharsets.UTF_8));
        }
        catch(java.security.GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }
}
