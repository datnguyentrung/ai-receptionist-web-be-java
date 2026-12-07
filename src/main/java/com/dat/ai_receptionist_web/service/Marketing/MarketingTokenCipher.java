package com.dat.ai_receptionist_web.service.Marketing;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;
import javax.crypto.Cipher;
import javax.crypto.spec.*;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.*;
/** Versioned AES-GCM envelope. The deployment key must be backed up separately from the database. */
@Service
public class MarketingTokenCipher {
    private final Environment environment;
    private final SecureRandom random = new SecureRandom();
    public MarketingTokenCipher(Environment environment) { this.environment=environment; }
    private byte[] key() {
        try {
            byte[] key=Base64.getDecoder().decode(environment.getRequiredProperty("marketing.credentials.encryption-key"));
            if(key.length!=32)throw new IllegalArgumentException();
            return key;
        } catch(RuntimeException e) { throw new IllegalStateException("MARKETING_ENCRYPTION_KEY_INVALID"); }
    }
    private byte[] aad(UUID tenant, UUID account) {
        return (tenant+":"+account).getBytes(StandardCharsets.UTF_8);
    }
    public String encrypt(UUID tenant, UUID account, String token) {
        if(token==null||token.isBlank()||token.length()>16384||token.chars().anyMatch(c->c<32||c==127))throw MarketingAccessService.invalid("Invalid access token");
        byte[] key=key();
        try {
            byte[] nonce=new byte[12];random.nextBytes(nonce);
            Cipher c=Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.ENCRYPT_MODE,new SecretKeySpec(key,"AES"),new GCMParameterSpec(128,nonce));
            c.updateAAD(aad(tenant,account));
            return "v1."+Base64.getEncoder().encodeToString(nonce)+"."+Base64.getEncoder().encodeToString(c.doFinal(token.strip().getBytes(StandardCharsets.UTF_8)));
        } catch(Exception e) { throw new IllegalStateException("MARKETING_TOKEN_ENCRYPTION_FAILED"); }
        finally { Arrays.fill(key,(byte)0); }
    }
    public String decrypt(UUID tenant, UUID account, String envelope) {
        if(envelope==null)throw new MarketingMetricProvider.Failure("CREDENTIAL_REQUIRED",null,false);
        byte[] key=key();
        try {
            String[] parts=envelope.split("\\.");
            if(parts.length!=3||!parts[0].equals("v1"))throw new IllegalArgumentException();
            byte[] nonce=Base64.getDecoder().decode(parts[1]);
            if(nonce.length!=12)throw new IllegalArgumentException();
            Cipher c=Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.DECRYPT_MODE,new SecretKeySpec(key,"AES"),new GCMParameterSpec(128,nonce));
            c.updateAAD(aad(tenant,account));
            return new String(c.doFinal(Base64.getDecoder().decode(parts[2])),StandardCharsets.UTF_8);
        } catch(Exception e) { throw new IllegalStateException("MARKETING_TOKEN_DECRYPTION_FAILED"); }
        finally { Arrays.fill(key,(byte)0); }
    }
}
