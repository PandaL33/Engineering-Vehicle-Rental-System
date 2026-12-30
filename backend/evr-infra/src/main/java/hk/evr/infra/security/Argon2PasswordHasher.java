package hk.evr.infra.security;

import hk.evr.common.auth.PasswordHasher;
import org.springframework.security.crypto.argon2.Argon2PasswordEncoder;
import org.springframework.stereotype.Component;

/** argon2id 口令哈希（方案 §9.4）。参数取 Spring Security 5.8 推荐值：salt 16 / hash 32 / p1 / 4MB / 3 次。 */
@Component
public class Argon2PasswordHasher implements PasswordHasher {

    /** salt 16 / hash 32 / parallelism 1 / memory 4096KB / iterations 3（argon2id）。 */
    private final Argon2PasswordEncoder encoder = new Argon2PasswordEncoder(16, 32, 1, 4096, 3);

    @Override
    public String hash(String rawPassword) {
        return encoder.encode(rawPassword);
    }

    @Override
    public boolean matches(String rawPassword, String encodedPassword) {
        if (rawPassword == null || encodedPassword == null || encodedPassword.isBlank()) {
            return false;
        }
        try {
            return encoder.matches(rawPassword, encodedPassword);
        } catch (IllegalArgumentException e) {
            return false;
        }
    }
}
