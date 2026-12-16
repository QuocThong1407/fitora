package vn.fitora.support;

import java.security.SecureRandom;
import java.time.Instant;
import java.util.HexFormat;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;

public final class TestJwtTokens {
    public static String create(UUID user, JdbcTemplate jdbc, JwtEncoder encoder) {
        UUID session = UUID.randomUUID();
        byte[] bytes = new byte[32]; new SecureRandom().nextBytes(bytes);
        jdbc.update("""
                INSERT INTO agent.auth_sessions(id,user_id,refresh_token_hash,expires_at)
                SELECT ?, id, ?, now() + interval '1 hour' FROM agent.users WHERE id = ?
                """, session, HexFormat.of().formatHex(bytes), user);
        Instant now = Instant.now();
        var claims = JwtClaimsSet.builder().issuer("fitora").subject(user.toString()).claim("sid", session.toString())
                .issuedAt(now).expiresAt(now.plusSeconds(900)).build();
        return encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims)).getTokenValue();
    }
}
