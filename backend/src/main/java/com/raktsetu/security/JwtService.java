package com.raktsetu.security;

import com.raktsetu.dto.auth.LoginResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;

@Service
public class JwtService {
    private static final String ISSUER = "raktsetu-ai-backend";

    private final JwtEncoder jwtEncoder;
    private long ttlSeconds;

    @org.springframework.beans.factory.annotation.Autowired
    void limitPilotSession(org.springframework.core.env.Environment environment) {
        if (environment.matchesProfiles("pilot")) ttlSeconds = Math.min(ttlSeconds, 900);
    }

    public JwtService(JwtEncoder jwtEncoder, @Value("${app.jwt.ttl-seconds}") long ttlSeconds) {
        if (ttlSeconds <= 0) {
            throw new IllegalArgumentException("app.jwt.ttl-seconds must be positive");
        }
        this.jwtEncoder = jwtEncoder;
        this.ttlSeconds = ttlSeconds;
    }

    public static final String AUTHENTICATION_VERSION = "authVersion";

    public String createAccessToken(LoginResponse user, long authenticationVersion) {
        if (authenticationVersion < 1) {
            throw new IllegalArgumentException("Authentication version must be positive");
        }
        Instant now = Instant.now();
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(ISSUER)
                .issuedAt(now)
                .expiresAt(now.plusSeconds(ttlSeconds))
                .id(java.util.UUID.randomUUID().toString())
                .subject(user.email())
                .claim("userId", user.userId().toString())
                .claim(AUTHENTICATION_VERSION, authenticationVersion)
                .claim("roles", List.of(user.role().name()))
                .claim("verified", user.verified())
                .build();

        return jwtEncoder.encode(JwtEncoderParameters.from(
                JwsHeader.with(MacAlgorithm.HS256).build(), claims)).getTokenValue();
    }

    public long getTtlSeconds() {
        return ttlSeconds;
    }
}
