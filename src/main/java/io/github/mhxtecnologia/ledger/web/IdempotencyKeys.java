package io.github.mhxtecnologia.ledger.web;

import java.util.regex.Pattern;

/** Regras do cabeçalho {@code Idempotency-Key}. */
final class IdempotencyKeys {

  static final String HEADER = "Idempotency-Key";
  static final String REPLAYED_HEADER = "Idempotent-Replayed";

  // Caracteres seguros e tamanho limitado: a chave vai para o banco e para logs.
  private static final Pattern VALID = Pattern.compile("[A-Za-z0-9_.:-]{8,128}");

  private IdempotencyKeys() {}

  static String require(String key) {
    if (key == null || !VALID.matcher(key).matches()) {
      throw new InvalidIdempotencyKeyException();
    }
    return key;
  }

  /** Cabeçalho ausente ou fora do formato. */
  static final class InvalidIdempotencyKeyException extends RuntimeException {
    InvalidIdempotencyKeyException() {
      super(HEADER + " header must have 8 to 128 characters from [A-Za-z0-9_.:-]");
    }
  }
}
