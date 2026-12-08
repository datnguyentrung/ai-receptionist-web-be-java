package com.dat.ai_receptionist_web.service.Crm;

import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.time.LocalDate;
import java.util.Locale;
import java.util.UUID;

/** A shared parent phone alone is not sufficient to identify a child. */
public final class LeadIdentity {
    private LeadIdentity() {}
    public static String name(String value) {
        return Normalizer.normalize(value.strip(), Normalizer.Form.NFKC).replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
    }
    public static String phone(String value) {
        String digits = value.replaceAll("[^0-9]", "");
        return digits.startsWith("84") && digits.length() == 11 ? "0" + digits.substring(2) : digits;
    }
    public static String lockKey(UUID tenant, String phone, LocalDate birthDate) {
        return tenant + ":lead-intake:" + UUID.nameUUIDFromBytes((phone(phone) + ":" + birthDate).getBytes(StandardCharsets.UTF_8));
    }
}
