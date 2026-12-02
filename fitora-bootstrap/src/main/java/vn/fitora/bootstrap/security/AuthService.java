package vn.fitora.bootstrap.security;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Locale;
import java.util.UUID;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Service;
import vn.fitora.core.auth.AuthStore;

@Service
public final class AuthService {
    private static final Duration ACCESS_LIFETIME = Duration.ofMinutes(15);
    private static final Duration SESSION_LIFETIME = Duration.ofDays(7);
    private final AuthStore store;
    private final JwtEncoder encoder;
    private final BCryptPasswordEncoder passwords = new BCryptPasswordEncoder();
    private final SecureRandom random = new SecureRandom();
    private final String dummyHash = passwords.encode("not-a-real-account-password");

    public AuthService(AuthStore store, JwtEncoder encoder) { this.store = store; this.encoder = encoder; }

    public Tokens register(String email, String password, String displayName) {
        validatePassword(password);
        UUID user = UUID.randomUUID(), session = UUID.randomUUID();
        String refresh = newRefresh();
        Instant expires = Instant.now().plus(SESSION_LIFETIME);
        var account = new AuthStore.Account(user, normalize(email), passwords.encode(password), displayName);
        if (!store.register(account, session, hash(refresh), expires)) throw new AuthFailure(AuthFailure.Reason.EMAIL_IN_USE);
        return tokens(user, session, refresh, expires);
    }

    public Tokens login(String email, String password) {
        validatePassword(password);
        var account = store.findByEmail(normalize(email));
        boolean valid = passwords.matches(password, account.map(AuthStore.Account::passwordHash).orElse(dummyHash));
        if (!valid || account.isEmpty()) throw new AuthFailure(AuthFailure.Reason.INVALID_CREDENTIALS);
        UUID session = UUID.randomUUID();
        String refresh = newRefresh();
        Instant expires = Instant.now().plus(SESSION_LIFETIME);
        store.createSession(session, account.get().id(), hash(refresh), expires);
        return tokens(account.get().id(), session, refresh, expires);
    }

    public Tokens refresh(String token) {
        validateRefresh(token);
        String replacement = newRefresh();
        var session = store.rotate(hash(token), hash(replacement))
                .orElseThrow(() -> new AuthFailure(AuthFailure.Reason.INVALID_REFRESH));
        return tokens(session.userId(), session.id(), replacement, session.expiresAt());
    }

    public void logout(String token) {
        validateRefresh(token);
        store.revokeByHash(hash(token));
    }

    private Tokens tokens(UUID user, UUID session, String refresh, Instant sessionExpiry) {
        Instant now = Instant.now();
        Instant expires = now.plus(ACCESS_LIFETIME).isBefore(sessionExpiry) ? now.plus(ACCESS_LIFETIME) : sessionExpiry;
        var claims = JwtClaimsSet.builder().issuer(JwtConfiguration.ISSUER).subject(user.toString())
                .issuedAt(now).expiresAt(expires).claim("sid", session.toString()).build();
        String access = encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims)).getTokenValue();
        return new Tokens(access, refresh, "Bearer", Math.max(0, Duration.between(now, expires).getSeconds()));
    }

    private String newRefresh() {
        byte[] bytes = new byte[32]; random.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
    private static String hash(String token) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.US_ASCII))); }
        catch (NoSuchAlgorithmException ex) { throw new IllegalStateException(ex); }
    }
    private static void validateRefresh(String token) {
        if (token == null || !token.matches("[A-Za-z0-9_-]{43}")) throw new AuthFailure(AuthFailure.Reason.INVALID_REFRESH);
    }
    private static void validatePassword(String password) {
        if (password == null || password.codePointCount(0, password.length()) < 8
                || password.getBytes(StandardCharsets.UTF_8).length > 72)
            throw new AuthFailure(AuthFailure.Reason.INVALID_REQUEST);
    }
    private static String normalize(String email) { return email.strip().toLowerCase(Locale.ROOT); }
    public record Tokens(String accessToken, String refreshToken, String tokenType, long expiresIn) { }
}
