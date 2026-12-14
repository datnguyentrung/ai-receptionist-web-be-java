package com.dat.ai_receptionist_web.service.Game.engine;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;

/**
 * Deterministic HMAC-SHA256 PRNG per GDD V6.0 Ch.09.
 * Uses rejection sampling to avoid modulo bias and tracks monotonic cursor.
 */
public final class HmacDeterministicRng {
    private static final long MAX_UINT32 = 0x1_0000_0000L;

    private final byte[] seedBytes;
    private long cursor;

    public HmacDeterministicRng(byte[] seedBytes, long initialCursor) {
        this.seedBytes = seedBytes.clone();
        this.cursor = initialCursor;
    }

    public static HmacDeterministicRng fromHexSeed(String hexSeed, long cursor) {
        byte[] bytes = hexSeed.getBytes(StandardCharsets.UTF_8);
        return new HmacDeterministicRng(bytes, cursor);
    }

    public long getCursor() {
        return cursor;
    }

    public long nextUint32() {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(seedBytes, "HmacSHA256"));
            byte[] counterBytes = ByteBuffer.allocate(8).putLong(cursor++).array();
            byte[] digest = mac.doFinal(counterBytes);
            return Integer.toUnsignedLong(ByteBuffer.wrap(digest, 0, 4).getInt());
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HMAC-SHA256 unavailable", e);
        }
    }

    public int nextInt(int bound) {
        if (bound <= 0) throw new IllegalArgumentException("bound must be > 0");
        long limit = MAX_UINT32 - (MAX_UINT32 % bound);
        while (true) {
            long r = nextUint32();
            if (r < limit) {
                return (int) (r % bound);
            }
        }
    }

    /** Returns true if roll in [0, 10000) is strictly less than basisPoints. */
    public boolean rollBasisPoints(int basisPoints) {
        if (basisPoints <= 0) return false;
        if (basisPoints >= 10000) return true;
        return nextInt(10000) < basisPoints;
    }
}
