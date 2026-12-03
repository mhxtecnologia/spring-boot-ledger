package io.github.mhxtecnologia.ledger.domain;

import java.util.UUID;

/**
 * Lançamento gravado numa conta, já com o saldo que a conta ficou depois dele. O saldo posterior
 * transforma o extrato numa trilha auditável: cada linha prova a anterior.
 */
public record Posting(
    UUID accountId, Direction direction, long amount, String currency, long balanceAfter) {

  /** A linha que desfaz este lançamento. */
  public PostingLine reversed() {
    return new PostingLine(accountId, direction.opposite(), amount, currency);
  }
}
