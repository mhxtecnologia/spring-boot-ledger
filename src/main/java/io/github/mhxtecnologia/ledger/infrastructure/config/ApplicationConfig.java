package io.github.mhxtecnologia.ledger.infrastructure.config;

import io.github.mhxtecnologia.ledger.application.AccountService;
import io.github.mhxtecnologia.ledger.application.LedgerService;
import io.github.mhxtecnologia.ledger.application.RetryPolicy;
import io.github.mhxtecnologia.ledger.application.port.AccountRepository;
import io.github.mhxtecnologia.ledger.application.port.IdempotencyStore;
import io.github.mhxtecnologia.ledger.application.port.JournalRepository;
import io.github.mhxtecnologia.ledger.application.port.UnitOfWork;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Liga os casos de uso aos adaptadores. A camada de aplicação não conhece o Spring: ela recebe as
 * portas pelo construtor, e é aqui que o contêiner faz essa ligação.
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(LedgerProperties.class)
public class ApplicationConfig {

  @Bean
  AccountService accountService(AccountRepository accounts, JournalRepository journal) {
    return new AccountService(accounts, journal);
  }

  @Bean
  LedgerService ledgerService(
      AccountRepository accounts,
      JournalRepository journal,
      IdempotencyStore idempotency,
      UnitOfWork unitOfWork,
      LedgerProperties properties) {
    LedgerProperties.Posting posting = properties.posting();
    RetryPolicy retry =
        new RetryPolicy(posting.maxAttempts(), posting.baseDelay(), posting.maxDelay());
    return new LedgerService(accounts, journal, idempotency, unitOfWork, retry);
  }
}
