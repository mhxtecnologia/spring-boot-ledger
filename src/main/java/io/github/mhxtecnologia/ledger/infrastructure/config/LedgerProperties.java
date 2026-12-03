package io.github.mhxtecnologia.ledger.infrastructure.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/** Configuração do serviço, validada na subida: faltou um valor, a aplicação nem inicia. */
@Validated
@ConfigurationProperties("ledger")
public record LedgerProperties(@Valid @NotNull Security security, @Valid @NotNull Posting posting) {

  /**
   * Como validar os tokens de acesso.
   *
   * @param issuer valor exato esperado no claim {@code iss}
   * @param audience valor que precisa estar no claim {@code aud}
   * @param jwkSetUri onde buscar as chaves públicas do provedor de identidade
   */
  public record Security(
      @NotBlank String issuer, @NotBlank String audience, @NotBlank String jwkSetUri) {}

  /**
   * Repetição das gravações que perdem a corrida do lock otimista.
   *
   * @param maxAttempts tentativas no total, contando a primeira
   */
  public record Posting(
      @Min(1) int maxAttempts, @NotNull Duration baseDelay, @NotNull Duration maxDelay) {}
}
