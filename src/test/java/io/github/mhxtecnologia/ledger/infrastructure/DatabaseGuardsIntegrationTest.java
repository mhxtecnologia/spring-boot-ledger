package io.github.mhxtecnologia.ledger.infrastructure;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.mhxtecnologia.ledger.IntegrationTest;
import io.github.mhxtecnologia.ledger.application.AccountService;
import io.github.mhxtecnologia.ledger.application.CreateAccountCommand;
import io.github.mhxtecnologia.ledger.domain.Account;
import io.github.mhxtecnologia.ledger.domain.AccountType;
import io.github.mhxtecnologia.ledger.domain.UuidV7;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * As travas que vivem no banco, testadas passando por cima da aplicação: mesmo com SQL direto, uma
 * partida torta não é gravada e o histórico não é reescrito.
 */
class DatabaseGuardsIntegrationTest extends IntegrationTest {

  @Autowired private JdbcClient jdbc;
  @Autowired private TransactionTemplate transactions;
  @Autowired private AccountService accounts;

  @Test
  void anUnbalancedEntryIsRejectedAtCommit() {
    Account cash = open();
    UUID entry = UuidV7.next();

    assertThatThrownBy(() ->
            transactions.executeWithoutResult(status -> {
              insertEntry(entry);
              insertPosting(entry, cash.id(), "DEBIT", 10);
            }))
        .isInstanceOf(RuntimeException.class)
        .hasStackTraceContaining("does not balance");
  }

  @Test
  void postingsCannotBeUpdatedOrDeleted() {
    Account cash = open();
    Account other = open();
    UUID entry = UuidV7.next();
    transactions.executeWithoutResult(status -> {
      insertEntry(entry);
      insertPosting(entry, cash.id(), "DEBIT", 10);
      insertPosting(entry, other.id(), "CREDIT", 10);
    });

    assertThatThrownBy(() ->
            jdbc.sql("UPDATE postings SET amount = 1 WHERE entry_id = :id")
                .param("id", entry)
                .update())
        .isInstanceOf(DataAccessException.class)
        .hasStackTraceContaining("append-only");
    assertThatThrownBy(() ->
            jdbc.sql("DELETE FROM journal_entries WHERE id = :id").param("id", entry).update())
        .isInstanceOf(DataAccessException.class)
        .hasStackTraceContaining("append-only");
  }

  private Account open() {
    String code = "guard-" + UUID.randomUUID().toString().substring(0, 13);
    return accounts.open(new CreateAccountCommand(code, code, AccountType.ASSET, "BRL", true));
  }

  private void insertEntry(UUID id) {
    jdbc.sql("INSERT INTO journal_entries (id, description, created_by) VALUES (:id, 'raw', 'sql')")
        .param("id", id)
        .update();
  }

  private void insertPosting(UUID entry, UUID account, String direction, long amount) {
    jdbc.sql(
            """
            INSERT INTO postings (entry_id, account_id, direction, amount, currency, balance_after)
            VALUES (:entry, :account, :direction, :amount, 'BRL', 0)
            """)
        .param("entry", entry)
        .param("account", account)
        .param("direction", direction)
        .param("amount", amount)
        .update();
  }
}
