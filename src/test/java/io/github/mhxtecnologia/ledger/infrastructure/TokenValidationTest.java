package io.github.mhxtecnologia.ledger.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import io.github.mhxtecnologia.ledger.infrastructure.config.SecurityConfig;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.function.Consumer;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtValidationException;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;

/**
 * As regras de validação do token, com tokens assinados de verdade: a mesma composição de
 * validadores que o {@link SecurityConfig} instala no decoder da aplicação.
 */
class TokenValidationTest {

  private static final String ISSUER = "http://localhost:8081/realms/ledger";
  private static final String AUDIENCE = "ledger-api";

  private static RSAKey signingKey;
  private static NimbusJwtDecoder decoder;

  @BeforeAll
  static void setUp() throws Exception {
    signingKey = new RSAKeyGenerator(2048).keyID("test").generate();
    decoder = NimbusJwtDecoder.withPublicKey(signingKey.toRSAPublicKey()).build();
    decoder.setJwtValidator(SecurityConfig.tokenValidator(ISSUER, AUDIENCE));
  }

  @Test
  void acceptsAValidTokenAndMapsScopesToAuthorities() throws Exception {
    Jwt jwt = decoder.decode(token(signingKey, claims -> {}));

    assertThat(jwt.getSubject()).isEqualTo("service-account");
    assertThat(new JwtAuthenticationConverter().convert(jwt).getAuthorities())
        .extracting(GrantedAuthority::getAuthority)
        .contains("SCOPE_ledger:read", "SCOPE_ledger:write");
  }

  @Test
  void rejectsAnotherIssuer() throws Exception {
    String token = token(signingKey, claims -> claims.issuer("https://evil.example/realms/ledger"));

    assertThatThrownBy(() -> decoder.decode(token)).isInstanceOf(JwtValidationException.class);
  }

  @Test
  void rejectsATokenForAnotherAudience() throws Exception {
    String token = token(signingKey, claims -> claims.audience("another-api"));

    assertThatThrownBy(() -> decoder.decode(token))
        .isInstanceOf(JwtValidationException.class)
        .hasMessageContaining("aud");
  }

  @Test
  void rejectsAnExpiredToken() throws Exception {
    Instant past = Instant.now().minusSeconds(600);
    String token =
        token(
            signingKey,
            claims ->
                claims.issueTime(Date.from(past)).expirationTime(Date.from(past.plusSeconds(60))));

    assertThatThrownBy(() -> decoder.decode(token)).isInstanceOf(JwtValidationException.class);
  }

  @Test
  void rejectsATokenSignedByAnotherKey() throws Exception {
    RSAKey attacker = new RSAKeyGenerator(2048).keyID("test").generate();

    assertThatThrownBy(() -> decoder.decode(token(attacker, claims -> {})))
        .isInstanceOf(BadJwtException.class);
  }

  private static String token(RSAKey key, Consumer<JWTClaimsSet.Builder> customize)
      throws Exception {
    Instant now = Instant.now();
    JWTClaimsSet.Builder claims =
        new JWTClaimsSet.Builder()
            .issuer(ISSUER)
            .audience(List.of(AUDIENCE))
            .subject("service-account")
            .issueTime(Date.from(now))
            .expirationTime(Date.from(now.plusSeconds(300)))
            .claim("scope", "ledger:read ledger:write");
    customize.accept(claims);
    SignedJWT jwt =
        new SignedJWT(
            new JWSHeader.Builder(JWSAlgorithm.RS256)
                .keyID(key.getKeyID())
                .type(JOSEObjectType.JWT)
                .build(),
            claims.build());
    jwt.sign(new RSASSASigner(key));
    return jwt.serialize();
  }
}
