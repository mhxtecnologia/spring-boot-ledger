package io.github.mhxtecnologia.ledger.application;

import io.github.mhxtecnologia.ledger.application.port.AccountRepository;
import io.github.mhxtecnologia.ledger.application.port.JournalRepository;
import io.github.mhxtecnologia.ledger.domain.Account;
import io.github.mhxtecnologia.ledger.domain.LedgerException;
import io.github.mhxtecnologia.ledger.domain.UuidV7;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;

/** Casos de uso de contas: abertura, consulta, listagem e extrato. */
public final class AccountService {

  public static final int MAX_PAGE_SIZE = 100;

  private final AccountRepository accounts;
  private final JournalRepository journal;

  public AccountService(AccountRepository accounts, JournalRepository journal) {
    this.accounts = accounts;
    this.journal = journal;
  }

  public Account open(CreateAccountCommand command) {
    if (command.type() == null) {
      throw new LedgerException.InvalidEntry("account type is required");
    }
    Account account =
        Account.open(
            UuidV7.next(),
            command.code(),
            command.name(),
            command.type(),
            command.currency(),
            command.allowNegativeBalance());
    return accounts.insert(account);
  }

  public Account get(UUID id) {
    return accounts.findById(id).orElseThrow(() -> new LedgerException.AccountNotFound(id));
  }

  public Page<Account> list(String afterCode, int limit) {
    int size = clamp(limit);
    List<Account> rows = accounts.list(afterCode, size + 1);
    return page(rows, size, Account::code);
  }

  public Page<StatementLine> statement(UUID accountId, long after, int limit) {
    get(accountId);
    int size = clamp(limit);
    List<StatementLine> rows = journal.statement(accountId, Math.max(after, 0), size + 1);
    return page(rows, size, line -> Long.toString(line.sequence()));
  }

  private static int clamp(int limit) {
    return Math.clamp(limit, 1, MAX_PAGE_SIZE);
  }

  // Busca um item a mais que o pedido: se ele vier, existe próxima página.
  private static <T> Page<T> page(List<T> rows, int size, Function<T, String> cursor) {
    if (rows.size() <= size) {
      return new Page<>(rows, null);
    }
    List<T> items = rows.subList(0, size);
    return new Page<>(items, cursor.apply(items.getLast()));
  }
}
