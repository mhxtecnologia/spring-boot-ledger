package io.github.mhxtecnologia.ledger.application;

/** A chave de idempotência já foi usada com outro conteúdo. */
public final class IdempotencyKeyReusedException extends RuntimeException {

  public IdempotencyKeyReusedException() {
    super("this Idempotency-Key was already used with a different request");
  }
}
