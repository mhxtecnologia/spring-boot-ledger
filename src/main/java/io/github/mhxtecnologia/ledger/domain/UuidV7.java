package io.github.mhxtecnologia.ledger.domain;

import java.security.SecureRandom;
import java.time.Clock;
import java.util.UUID;

/**
 * Gera UUIDs versão 7 (RFC 9562): 48 bits de timestamp em milissegundos seguidos de bits
 * aleatórios. Ordenados pelo tempo, eles mantêm o índice da chave primária compacto, ao contrário
 * do UUID v4 que espalha as inserções pela árvore.
 */
public final class UuidV7 {

  private static final SecureRandom RANDOM = new SecureRandom();

  private UuidV7() {}

  public static UUID next() {
    return next(Clock.systemUTC());
  }

  static UUID next(Clock clock) {
    long millis = clock.millis();
    long randA = RANDOM.nextInt(1 << 12);
    long randB = RANDOM.nextLong();

    long msb = (millis << 16) | (0x7L << 12) | randA;
    // Variante IETF (bits 10) nos dois bits mais altos da metade baixa.
    long lsb = (randB & 0x3FFF_FFFF_FFFF_FFFFL) | 0x8000_0000_0000_0000L;
    return new UUID(msb, lsb);
  }
}
