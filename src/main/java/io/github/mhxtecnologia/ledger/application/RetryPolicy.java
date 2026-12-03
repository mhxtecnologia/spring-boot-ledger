package io.github.mhxtecnologia.ledger.application;

import java.time.Duration;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Quantas vezes repetir uma gravação que perdeu a corrida do lock otimista, e quanto esperar entre
 * as tentativas: backoff exponencial com jitter total, para que as transações que colidiram não
 * colidam de novo no mesmo instante.
 */
public record RetryPolicy(int maxAttempts, Duration baseDelay, Duration maxDelay) {

  public RetryPolicy {
    if (maxAttempts < 1) {
      throw new IllegalArgumentException("maxAttempts must be at least 1");
    }
  }

  void pause(int attempt) {
    long cap = Math.min(maxDelay.toMillis(), baseDelay.toMillis() << Math.min(attempt - 1, 20));
    if (cap <= 0) {
      return;
    }
    try {
      Thread.sleep(ThreadLocalRandom.current().nextLong(cap + 1));
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException("interrupted while retrying", e);
    }
  }
}
