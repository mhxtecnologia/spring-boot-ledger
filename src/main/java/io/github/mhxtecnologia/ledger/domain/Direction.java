package io.github.mhxtecnologia.ledger.domain;

/** Lado de um lançamento: débito ou crédito. */
public enum Direction {
  DEBIT,
  CREDIT;

  /** O lado oposto, usado para estornar um lançamento. */
  public Direction opposite() {
    return this == DEBIT ? CREDIT : DEBIT;
  }
}
