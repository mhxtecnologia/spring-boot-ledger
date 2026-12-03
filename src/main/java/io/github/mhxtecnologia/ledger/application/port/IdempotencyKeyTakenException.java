package io.github.mhxtecnologia.ledger.application.port;

/** A chave de idempotência já foi gravada por outra requisição. */
public final class IdempotencyKeyTakenException extends RuntimeException {

  public IdempotencyKeyTakenException() {
    super("idempotency key already recorded");
  }
}
