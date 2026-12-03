package io.github.mhxtecnologia.ledger.application.port;

import java.util.Optional;
import java.util.UUID;

/** Registro das chaves de idempotência, uma por cliente e por chave. */
public interface IdempotencyStore {

  Optional<StoredKey> find(String clientId, String key);

  /**
   * Reserva a chave para a partida {@code entryId}, dentro da transação atual. Se outra transação
   * reservou a mesma chave e ainda não terminou, esta espera por ela.
   *
   * @throws IdempotencyKeyTakenException se a chave já estiver gravada
   */
  void claim(String clientId, String key, String fingerprint, UUID entryId);

  /** O que foi gravado para uma chave: a impressão digital do pedido e a partida resultante. */
  record StoredKey(String fingerprint, UUID entryId) {}
}
