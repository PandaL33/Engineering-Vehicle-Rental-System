package hk.evr.common.auth;

/** 口令哈希（方案 §9.4：argon2id）。实现放 infra，便于测试替身。 */
public interface PasswordHasher {

    String hash(String rawPassword);

    boolean matches(String rawPassword, String encodedPassword);
}
