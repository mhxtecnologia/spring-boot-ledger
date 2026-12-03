package io.github.mhxtecnologia.ledger.infrastructure.config;

import java.util.List;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimNames;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.web.SecurityFilterChain;

/**
 * Resource server OAuth 2.0: toda rota da API exige um token de acesso RS256 emitido pelo provedor
 * de identidade, com {@code iss} e {@code aud} conferidos. Cada operação pede um escopo.
 */
@Configuration(proxyBeanMethods = false)
public class SecurityConfig {

  static final String READ = "SCOPE_ledger:read";
  static final String WRITE = "SCOPE_ledger:write";
  static final String ADMIN = "SCOPE_ledger:admin";

  @Bean
  SecurityFilterChain apiSecurity(HttpSecurity http) throws Exception {
    http
        // A API autentica só pelo cabeçalho Authorization, que o navegador nunca envia sozinho:
        // nela não há CSRF a explorar. A proteção continua ligada para qualquer outra rota.
        .csrf(csrf -> csrf.ignoringRequestMatchers("/api/**"))
        .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        .authorizeHttpRequests(auth ->
            auth.requestMatchers(
                    "/actuator/health",
                    "/actuator/health/**",
                    "/v3/api-docs",
                    "/v3/api-docs/**",
                    "/swagger-ui.html",
                    "/swagger-ui/**")
                .permitAll()
                .requestMatchers(HttpMethod.POST, "/api/v1/accounts")
                .hasAuthority(ADMIN)
                .requestMatchers(HttpMethod.POST, "/api/v1/journal-entries/**")
                .hasAuthority(WRITE)
                .requestMatchers(HttpMethod.GET, "/api/v1/**")
                .hasAuthority(READ)
                // O que não foi liberado acima é negado, mesmo que a rota exista.
                .anyRequest()
                .denyAll())
        .oauth2ResourceServer(oauth -> oauth.jwt(Customizer.withDefaults()));
    return http.build();
  }

  @Bean
  JwtDecoder jwtDecoder(LedgerProperties properties) {
    LedgerProperties.Security security = properties.security();
    NimbusJwtDecoder decoder =
        NimbusJwtDecoder.withJwkSetUri(security.jwkSetUri())
            .jwsAlgorithm(SignatureAlgorithm.RS256)
            .build();
    decoder.setJwtValidator(tokenValidator(security.issuer(), security.audience()));
    return decoder;
  }

  /** Validações além da assinatura: validade no tempo, emissor exato e público da API. */
  public static OAuth2TokenValidator<Jwt> tokenValidator(String issuer, String audience) {
    OAuth2TokenValidator<Jwt> audienceValidator =
        new JwtClaimValidator<List<String>>(
            JwtClaimNames.AUD, aud -> aud != null && aud.contains(audience));
    return new DelegatingOAuth2TokenValidator<>(
        List.of(JwtValidators.createDefaultWithIssuer(issuer), audienceValidator));
  }
}
