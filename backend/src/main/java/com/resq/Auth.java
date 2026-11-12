package com.resq;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.HexFormat;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

/** Password hashing (never store plain passwords) + checking who is calling the API. */
@Component
public class Auth {
    private static final SecureRandom RANDOM = new SecureRandom();
    private final UserRepo users;
    private final TokenRepo tokens;

    public Auth(UserRepo users, TokenRepo tokens) {
        this.users = users;
        this.tokens = tokens;
    }

    private static String pbkdf2(String password, String salt) {
        try {
            PBEKeySpec spec = new PBEKeySpec(password.toCharArray(), salt.getBytes(StandardCharsets.UTF_8), 100_000, 256);
            return HexFormat.of().formatHex(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded());
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    public String hash(String password) {
        byte[] s = new byte[8];
        RANDOM.nextBytes(s);
        String salt = HexFormat.of().formatHex(s);
        return salt + "$" + pbkdf2(password, salt);
    }

    public boolean verify(String password, String stored) {
        String[] parts = stored.split("\\$");
        return MessageDigest.isEqual(pbkdf2(password, parts[0]).getBytes(StandardCharsets.UTF_8),
                parts[1].getBytes(StandardCharsets.UTF_8));
    }

    public String newToken() {
        byte[] b = new byte[24];
        RANDOM.nextBytes(b);
        return HexFormat.of().formatHex(b);
    }

    /** Returns the logged-in user, or null if no valid session (for optional-auth endpoints). */
    public User optional(String header) {
        if (header == null || !header.startsWith("Bearer ")) return null;
        Token t = tokens.findById(header.substring(7)).orElse(null);
        if (t == null) return null;
        return users.findById(t.userId).orElse(null);
    }

    /** Returns the logged-in user, or stops the request with 401 / 403. Pass roles to restrict access. */
    public User require(String header, String... roles) {
        if (header == null || !header.startsWith("Bearer "))
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Please sign in");
        Token t = tokens.findById(header.substring(7)).orElse(null);
        User u = t == null ? null : users.findById(t.userId).orElse(null);
        if (u == null)
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Session expired, please sign in again");
        if (roles.length > 0 && !Arrays.asList(roles).contains(u.role))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You are not allowed to do this");
        return u;
    }
}
