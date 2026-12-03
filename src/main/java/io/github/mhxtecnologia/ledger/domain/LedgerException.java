package io.github.mhxtecnologia.ledger.domain;

/**
 * Violação de uma regra do razão. Cada subclasse representa um motivo que o cliente consegue
 * entender e corrigir; a camada web traduz cada uma para um status HTTP.
 */
public abstract sealed class LedgerException extends RuntimeException
    permits LedgerException.InvalidEntry,
        LedgerException.Unbalanced,
        LedgerException.CurrencyMismatch,
        LedgerException.InsufficientFunds,
        LedgerException.AccountNotFound,
        LedgerException.EntryNotFound,
        LedgerException.AlreadyReversed,
        LedgerException.DuplicateAccountCode {

  private LedgerException(String message) {
    super(message);
  }

  /** Código estável, em inglês, que vai no campo {@code code} do problem detail. */
  public abstract String code();

  public static final class InvalidEntry extends LedgerException {
    public InvalidEntry(String message) {
      super(message);
    }

    @Override
    public String code() {
      return "invalid_entry";
    }
  }

  public static final class Unbalanced extends LedgerException {
    public Unbalanced(String currency, long debits, long credits) {
      super(
          "debits (%d) and credits (%d) in %s do not balance".formatted(debits, credits, currency));
    }

    @Override
    public String code() {
      return "unbalanced_entry";
    }
  }

  public static final class CurrencyMismatch extends LedgerException {
    public CurrencyMismatch(String accountCode, String expected, String given) {
      super("account %s is in %s, not %s".formatted(accountCode, expected, given));
    }

    @Override
    public String code() {
      return "currency_mismatch";
    }
  }

  public static final class InsufficientFunds extends LedgerException {
    public InsufficientFunds(String accountCode) {
      super("account %s does not allow a negative balance".formatted(accountCode));
    }

    @Override
    public String code() {
      return "insufficient_funds";
    }
  }

  public static final class AccountNotFound extends LedgerException {
    public AccountNotFound(Object id) {
      super("account %s not found".formatted(id));
    }

    @Override
    public String code() {
      return "account_not_found";
    }
  }

  public static final class EntryNotFound extends LedgerException {
    public EntryNotFound(Object id) {
      super("journal entry %s not found".formatted(id));
    }

    @Override
    public String code() {
      return "entry_not_found";
    }
  }

  public static final class AlreadyReversed extends LedgerException {
    public AlreadyReversed(Object id) {
      super("journal entry %s was already reversed".formatted(id));
    }

    @Override
    public String code() {
      return "already_reversed";
    }
  }

  public static final class DuplicateAccountCode extends LedgerException {
    public DuplicateAccountCode(String code) {
      super("an account with code %s already exists".formatted(code));
    }

    @Override
    public String code() {
      return "duplicate_account_code";
    }
  }
}
