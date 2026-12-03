package io.github.mhxtecnologia.ledger.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.mhxtecnologia.ledger.IntegrationTest;
import io.github.mhxtecnologia.ledger.application.AccountService;
import io.github.mhxtecnologia.ledger.application.CreateAccountCommand;
import io.github.mhxtecnologia.ledger.application.LedgerService;
import io.github.mhxtecnologia.ledger.application.PostEntryCommand;
import io.github.mhxtecnologia.ledger.application.PostingOutcome;
import io.github.mhxtecnologia.ledger.domain.Account;
import io.github.mhxtecnologia.ledger.domain.AccountType;
import io.github.mhxtecnologia.ledger.domain.Direction;
import io.github.mhxtecnologia.ledger.domain.PostingLine;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Corridas de verdade contra o PostgreSQL: várias threads disputando as mesmas contas e a mesma
 * chave de idempotência, todas liberadas ao mesmo tempo por um latch.
 */
class ConcurrencyIntegrationTest extends IntegrationTest {

  private static final int THREADS = 16;

  @Autowired private AccountService accounts;
  @Autowired private LedgerService ledger;
  @Autowired private JdbcClient jdbc;

  @Test
  void concurrentTransfersNeverLoseAnUpdate() throws Exception {
    Account from = open(AccountType.ASSET, true);
    Account to = open(AccountType.ASSET, false);
    int transfers = 60;

    List<Callable<PostingOutcome>> tasks = new ArrayList<>();
    for (int i = 0; i < transfers; i++) {
      tasks.add(() -> ledger.post("client", "transfer-" + UUID.randomUUID(), move(from, to, 1)));
    }
    List<PostingOutcome> outcomes = runTogether(tasks);

    assertThat(outcomes).hasSize(transfers);
    assertThat(accounts.get(from.id()).balance()).isEqualTo(-transfers);
    assertThat(accounts.get(to.id()).balance()).isEqualTo(transfers);
    // Cada lançamento guardou o saldo que deixou: na conta de destino eles são exatamente 1..N,
    // sem repetição. Uma atualização perdida apareceria como saldo repetido.
    List<Long> balancesAfter =
        jdbc.sql("SELECT balance_after FROM postings WHERE account_id = :id ORDER BY id")
            .param("id", to.id())
            .query(Long.class)
            .list();
    assertThat(balancesAfter).containsExactlyInAnyOrderElementsOf(range(transfers));
  }

  @Test
  void concurrentDuplicatesOfOneKeyPostExactlyOnce() throws Exception {
    Account from = open(AccountType.ASSET, true);
    Account to = open(AccountType.ASSET, false);
    String key = "dup-" + UUID.randomUUID();

    List<Callable<PostingOutcome>> tasks = new ArrayList<>();
    for (int i = 0; i < THREADS; i++) {
      tasks.add(() -> ledger.post("client", key, move(from, to, 7)));
    }
    List<PostingOutcome> outcomes = runTogether(tasks);

    Set<UUID> ids = outcomes.stream().map(o -> o.entry().id()).collect(Collectors.toSet());
    assertThat(ids).hasSize(1);
    assertThat(outcomes).filteredOn(o -> !o.replayed()).hasSize(1);
    assertThat(accounts.get(to.id()).balance()).isEqualTo(7);
  }

  @Test
  void debitsAndCreditsCancelOutAcrossTheWholeLedger() {
    // Invariante contábil global: débitos e créditos de todos os lançamentos se anulam.
    Long net =
        jdbc.sql(
                """
                SELECT coalesce(sum(CASE direction WHEN 'DEBIT' THEN amount ELSE -amount END), 0)
                FROM postings
                """)
            .query(Long.class)
            .single();
    assertThat(net).isZero();
  }

  private Account open(AccountType type, boolean allowNegative) {
    String code = "acc-" + UUID.randomUUID().toString().substring(0, 13);
    return accounts.open(new CreateAccountCommand(code, code, type, "BRL", allowNegative));
  }

  private static PostEntryCommand move(Account from, Account to, long amount) {
    return new PostEntryCommand(
        "Transfer",
        List.of(
            new PostingLine(to.id(), Direction.DEBIT, amount, "BRL"),
            new PostingLine(from.id(), Direction.CREDIT, amount, "BRL")));
  }

  private static <T> List<T> runTogether(List<Callable<T>> tasks) throws Exception {
    CountDownLatch start = new CountDownLatch(1);
    try (ExecutorService pool = Executors.newFixedThreadPool(THREADS)) {
      List<Future<T>> futures = new ArrayList<>();
      for (Callable<T> task : tasks) {
        futures.add(
            pool.submit(() -> {
              start.await();
              return task.call();
            }));
      }
      start.countDown();
      List<T> results = new ArrayList<>();
      for (Future<T> future : futures) {
        results.add(future.get());
      }
      return results;
    }
  }

  private static List<Long> range(int n) {
    List<Long> values = new ArrayList<>();
    for (long i = 1; i <= n; i++) {
      values.add(i);
    }
    return values;
  }
}
