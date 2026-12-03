package io.github.mhxtecnologia.ledger.domain;

import java.time.Instant;
import java.util.Currency;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Conta do razão. Imutável: aplicar um lançamento devolve uma nova instância com o saldo e a versão
 * seguintes. A {@code version} é a base do lock otimista na persistência.
 *
 * @param balance saldo em unidades mínimas da moeda (centavos), do ponto de vista do lado normal
 */
public record Account(
    UUID id,
    String code,
    String name,
    AccountType type,
    String currency,
    boolean allowNegativeBalance,
    long balance,
    long version,
    Instant createdAt) {

  private static final Pattern CODE = Pattern.compile("[a-z0-9][a-z0-9:._-]{0,63}");

  public Account {
    Objects.requireNonNull(id, "id");
    Objects.requireNonNull(type, "type");
    if (code == null || !CODE.matcher(code).matches()) {
      throw new LedgerException.InvalidEntry(
          "account code must match " + CODE.pattern() + " (lowercase, up to 64 chars)");
    }
    if (name == null || name.isBlank() || name.length() > 200) {
      throw new LedgerException.InvalidEntry("account name must have 1 to 200 characters");
    }
    requireCurrency(currency);
  }

  /** Conta nova, com saldo zero. */
  public static Account open(
      UUID id,
      String code,
      String name,
      AccountType type,
      String currency,
      boolean allowNegativeBalance) {
    return new Account(id, code, name, type, currency, allowNegativeBalance, 0, 0, null);
  }

  /**
   * Aplica um lançamento e devolve a conta com o novo saldo. Rejeita o lançamento se ele deixar
   * negativa uma conta que não permite saldo negativo.
   */
  public Account apply(Direction direction, long amount) {
    long next = Math.addExact(balance, type.signedEffect(direction, amount));
    if (next < 0 && !allowNegativeBalance) {
      throw new LedgerException.InsufficientFunds(code);
    }
    return new Account(
        id, code, name, type, currency, allowNegativeBalance, next, version + 1, createdAt);
  }

  /** Valida um código de moeda ISO 4217. */
  public static void requireCurrency(String currency) {
    if (currency == null || currency.length() != 3) {
      throw new LedgerException.InvalidEntry("currency must be an ISO 4217 code");
    }
    try {
      Currency.getInstance(currency);
    } catch (IllegalArgumentException e) {
      throw new LedgerException.InvalidEntry("unknown currency " + currency);
    }
  }
}
