package io.github.mhxtecnologia.ledger.domain;

/**
 * Natureza contábil da conta. Ativo e despesa crescem a débito; passivo, patrimônio e receita
 * crescem a crédito. O saldo de cada conta é guardado do ponto de vista do seu lado normal, então
 * um saldo positivo sempre significa "a conta tem valor".
 */
public enum AccountType {
  ASSET(Direction.DEBIT),
  EXPENSE(Direction.DEBIT),
  LIABILITY(Direction.CREDIT),
  EQUITY(Direction.CREDIT),
  REVENUE(Direction.CREDIT);

  private final Direction normalSide;

  AccountType(Direction normalSide) {
    this.normalSide = normalSide;
  }

  public Direction normalSide() {
    return normalSide;
  }

  /** Quanto um lançamento soma (ou subtrai) do saldo de uma conta deste tipo. */
  public long signedEffect(Direction direction, long amount) {
    return direction == normalSide ? amount : Math.negateExact(amount);
  }
}
