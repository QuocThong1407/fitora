package vn.fitora.bootstrap.security;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.UUID;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import com.nimbusds.jose.jwk.source.ImmutableSecret;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.JwtIssuerValidator;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import vn.fitora.core.auth.AuthStore;

@Configuration(proxyBeanMethods = false)
class JwtConfiguration {
    static final String ISSUER = "fitora";

    @Bean
    SecretKey jwtKey(@Value("${fitora.security.jwt-secret:}") String encoded) {
        byte[] bytes;
        try { bytes = Base64.getDecoder().decode(encoded.getBytes(StandardCharsets.US_ASCII)); }
        catch (IllegalArgumentException ex) { throw new IllegalStateException("JWT secret must be Base64 encoded."); }
        if (bytes.length < 32) throw new IllegalStateException("JWT secret must contain at least 32 random bytes.");
        return new SecretKeySpec(bytes, "HmacSHA256");
    }

    @Bean
    JwtEncoder jwtEncoder(SecretKey key) { return new NimbusJwtEncoder(new ImmutableSecret<>(key)); }

    @Bean
    JwtDecoder jwtDecoder(SecretKey key, AuthStore store) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withSecretKey(key).build();
        OAuth2TokenValidator<Jwt> sessionValidator = jwt -> {
            try {
                if (jwt.getExpiresAt() == null || jwt.getIssuedAt() == null) throw new IllegalArgumentException();
                UUID userId = UUID.fromString(jwt.getSubject());
                UUID sessionId = UUID.fromString(jwt.getClaimAsString("sid"));
                if (store.active(sessionId, userId)) return OAuth2TokenValidatorResult.success();
            } catch (IllegalArgumentException | NullPointerException ex) {
                // Malformed or missing identity claim is invalid.
            }
            return OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token"));
        };
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                new JwtTimestampValidator(java.time.Duration.ZERO), new JwtIssuerValidator(ISSUER), sessionValidator));
        return decoder;
    }
}
