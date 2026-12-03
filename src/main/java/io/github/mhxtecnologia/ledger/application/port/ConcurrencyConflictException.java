package io.github.mhxtecnologia.ledger.application.port;

/** Outra transação alterou uma conta entre a leitura e a gravação (lock otimista). */
public final class ConcurrencyConflictException extends RuntimeException {

  public ConcurrencyConflictException(String message) {
    super(message);
  }
}
