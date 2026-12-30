package hk.evr.common.util;

import java.security.SecureRandom;
import java.time.Instant;
import java.util.UUID;

/**
 * UUIDv7（时间有序）：前 48 位毫秒时间戳 + 74 位随机，方案 §3.0「应用层生成 UUIDv7」。
 *
 * <p>单测口径：同毫秒内多次生成的字典序仍随时间单调不减（同毫秒内允许相等）。
 */
public final class UuidV7 {

    private static final SecureRandom RANDOM = new SecureRandom();

    private UuidV7() {
    }

    public static UUID generate() {
        return generate(Instant.now().toEpochMilli());
    }

    public static UUID generate(long epochMilli) {
        byte[] value = new byte[16];
        RANDOM.nextBytes(value);
        // 48 bit 时间戳（大端）
        value[0] = (byte) ((epochMilli >>> 40) & 0xFF);
        value[1] = (byte) ((epochMilli >>> 32) & 0xFF);
        value[2] = (byte) ((epochMilli >>> 24) & 0xFF);
        value[3] = (byte) ((epochMilli >>> 16) & 0xFF);
        value[4] = (byte) ((epochMilli >>> 8) & 0xFF);
        value[5] = (byte) (epochMilli & 0xFF);
        // version = 7
        value[6] = (byte) ((value[6] & 0x0F) | 0x70);
        // variant = RFC 4122
        value[8] = (byte) ((value[8] & 0x3F) | 0x80);

        long msb = 0;
        long lsb = 0;
        for (int i = 0; i < 8; i++) {
            msb = (msb << 8) | (value[i] & 0xFF);
        }
        for (int i = 8; i < 16; i++) {
            lsb = (lsb << 8) | (value[i] & 0xFF);
        }
        return new UUID(msb, lsb);
    }

    public static String asString() {
        return generate().toString();
    }
}
