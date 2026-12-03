package io.github.mhxtecnologia.ledger.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.mhxtecnologia.ledger.application.port.AccountRepository;
import io.github.mhxtecnologia.ledger.application.port.ConcurrencyConflictException;
import io.github.mhxtecnologia.ledger.application.port.IdempotencyKeyTakenException;
import io.github.mhxtecnologia.ledger.application.port.IdempotencyStore;
import io.github.mhxtecnologia.ledger.application.port.JournalRepository;
import io.github.mhxtecnologia.ledger.application.port.UnitOfWork;
import io.github.mhxtecnologia.ledger.domain.Account;
import io.github.mhxtecnologia.ledger.domain.AccountType;
import io.github.mhxtecnologia.ledger.domain.Direction;
import io.github.mhxtecnologia.ledger.domain.JournalEntry;
import io.github.mhxtecnologia.ledger.domain.LedgerException;
import io.github.mhxtecnologia.ledger.domain.PostingLine;
import io.github.mhxtecnologia.ledger.domain.UuidV7;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Regras do caso de uso com portas em memória: idempotência, repetição após conflito e estorno. A
 * mesma lógica contra o PostgreSQL de verdade fica nos testes de integração.
 */
class LedgerServiceTest {

  private final InMemoryAccounts accounts = new InMemoryAccounts();
  private final InMemoryJournal journal = new InMemoryJournal();
  private final InMemoryIdempotency idempotency = new InMemoryIdempotency();
  private final RollbackUnitOfWork unitOfWork = new RollbackUnitOfWork();
  private LedgerService service;
  private Account cash;
  private Account equity;

  @BeforeEach
  void setUp() {
    service = serviceWith(3);
    cash =
        accounts.insert(
            Account.open(UuidV7.next(), "cash", "Cash", AccountType.ASSET, "BRL", false));
    equity =
        accounts.insert(
            Account.open(UuidV7.next(), "equity", "Equity", AccountType.EQUITY, "BRL", false));
  }

  @Test
  void postsAnEntryAndUpdatesBalances() {
    PostingOutcome outcome = service.post("client", "key-0001", capital(500));

    assertThat(outcome.replayed()).isFalse();
    assertThat(outcome.entry().createdBy()).isEqualTo("client");
    assertThat(accounts.byId.get(cash.id()).balance()).isEqualTo(500);
    assertThat(accounts.byId.get(equity.id()).balance()).isEqualTo(500);
  }

  @Test
  void sameKeyAndSameRequestReplaysWithoutPostingTwice() {
    PostingOutcome first = service.post("client", "key-0001", capital(500));
    PostingOutcome second = service.post("client", "key-0001", capital(500));

    assertThat(second.replayed()).isTrue();
    assertThat(second.entry().id()).isEqualTo(first.entry().id());
    assertThat(journal.entries).hasSize(1);
    assertThat(accounts.byId.get(cash.id()).balance()).isEqualTo(500);
  }

  @Test
  void sameKeyWithADifferentRequestIsRejected() {
    service.post("client", "key-0001", capital(500));

    assertThatThrownBy(() -> service.post("client", "key-0001", capital(501)))
        .isInstanceOf(IdempotencyKeyReusedException.class);
  }

  @Test
  void keysAreScopedPerClient() {
    service.post("client-a", "key-0001", capital(500));
    PostingOutcome other = service.post("client-b", "key-0001", capital(500));

    assertThat(other.replayed()).isFalse();
    assertThat(journal.entries).hasSize(2);
  }

  @Test
  void aFailedRequestDoesNotBurnTheKey() {
    assertThatThrownBy(() -> service.post("client", "key-0001", withdraw(1)))
        .isInstanceOf(LedgerException.InsufficientFunds.class);

    PostingOutcome retried = service.post("client", "key-0001", capital(10));
    assertThat(retried.replayed()).isFalse();
  }

  @Test
  void retriesAfterAnOptimisticLockConflict() {
    accounts.conflictsToThrow = 2;

    PostingOutcome outcome = service.post("client", "key-0001", capital(500));

    assertThat(outcome.replayed()).isFalse();
    assertThat(unitOfWork.attempts).isEqualTo(3);
    assertThat(journal.entries).hasSize(1);
  }

  @Test
  void givesUpAfterTheConfiguredNumberOfAttempts() {
    accounts.conflictsToThrow = 3;

    assertThatThrownBy(() -> service.post("client", "key-0001", capital(500)))
        .isInstanceOf(ConcurrencyConflictException.class);
    assertThat(unitOfWork.attempts).isEqualTo(3);
    assertThat(journal.entries).isEmpty();
  }

  @Test
  void aConcurrentDuplicateThatLostTheRaceReturnsTheWinner() {
    PostingOutcome winner = service.post("client", "key-0001", capital(500));
    // Simula a outra requisição: ela leu "chave livre" antes de o vencedor gravar.
    idempotency.hideNextFind = true;

    PostingOutcome loser = service.post("client", "key-0001", capital(500));

    assertThat(loser.replayed()).isTrue();
    assertThat(loser.entry().id()).isEqualTo(winner.entry().id());
  }

  @Test
  void reversalUndoesTheEntryOnlyOnce() {
    JournalEntry original = service.post("client", "key-0001", capital(500)).entry();

    PostingOutcome reversal = service.reverse("client", "key-0002", original.id(), null);

    assertThat(reversal.entry().reversesId()).isEqualTo(original.id());
    assertThat(reversal.entry().description()).isEqualTo("Reversal of Capital");
    assertThat(accounts.byId.get(cash.id()).balance()).isZero();
    assertThatThrownBy(() -> service.reverse("client", "key-0003", original.id(), "again"))
        .isInstanceOf(LedgerException.AlreadyReversed.class);
    assertThatThrownBy(() -> service.reverse("client", "key-0004", reversal.entry().id(), null))
        .isInstanceOf(LedgerException.InvalidEntry.class);
  }

  @Test
  void reversingAMissingEntryFails() {
    assertThatThrownBy(() -> service.reverse("client", "key-0001", UUID.randomUUID(), null))
        .isInstanceOf(LedgerException.EntryNotFound.class);
  }

  @Test
  void fingerprintDependsOnEveryField() {
    String base = LedgerService.fingerprint(capital(500));

    assertThat(LedgerService.fingerprint(capital(500))).isEqualTo(base);
    assertThat(LedgerService.fingerprint(capital(501))).isNotEqualTo(base);
    assertThat(LedgerService.fingerprint(new PostEntryCommand("Other", capital(500).lines())))
        .isNotEqualTo(base);
  }

  @Test
  void accountServicePagesWithACursor() {
    AccountService accountService = new AccountService(accounts, journal);
    for (int i = 0; i < 3; i++) {
      accountService.open(
          new CreateAccountCommand("z-" + i, "Z " + i, AccountType.ASSET, "BRL", false));
    }

    Page<Account> first = accountService.list(null, 3);
    Page<Account> second = accountService.list(first.nextCursor(), 3);

    assertThat(first.items()).extracting(Account::code).containsExactly("cash", "equity", "z-0");
    assertThat(second.items()).extracting(Account::code).containsExactly("z-1", "z-2");
    assertThat(second.nextCursor()).isNull();
    assertThatThrownBy(() -> accountService.get(UUID.randomUUID()))
        .isInstanceOf(LedgerException.AccountNotFound.class);
    assertThatThrownBy(
            () -> accountService.open(new CreateAccountCommand("x", "X", null, "BRL", false)))
        .isInstanceOf(LedgerException.InvalidEntry.class);
  }

  private LedgerService serviceWith(int attempts) {
    return new LedgerService(
        accounts,
        journal,
        idempotency,
        unitOfWork,
        new RetryPolicy(attempts, Duration.ZERO, Duration.ZERO));
  }

  private PostEntryCommand capital(long amount) {
    return new PostEntryCommand(
        "Capital",
        List.of(
            new PostingLine(cash.id(), Direction.DEBIT, amount, "BRL"),
            new PostingLine(equity.id(), Direction.CREDIT, amount, "BRL")));
  }

  private PostEntryCommand withdraw(long amount) {
    return new PostEntryCommand(
        "Withdraw",
        List.of(
            new PostingLine(cash.id(), Direction.CREDIT, amount, "BRL"),
            new PostingLine(equity.id(), Direction.DEBIT, amount, "BRL")));
  }

  // --- Portas em memória. A "transação" guarda uma cópia do estado e a restaura em caso de erro.

  private final class RollbackUnitOfWork implements UnitOfWork {
    int attempts;

    @Override
    public <T> T inTransaction(Supplier<T> work) {
      attempts++;
      Map<UUID, Account> accountsBefore = new HashMap<>(accounts.byId);
      Map<UUID, JournalEntry> journalBefore = new HashMap<>(journal.entries);
      Map<String, IdempotencyStore.StoredKey> keysBefore = new HashMap<>(idempotency.keys);
      try {
        return work.get();
      } catch (RuntimeException e) {
        accounts.byId.clear();
        accounts.byId.putAll(accountsBefore);
        journal.entries.clear();
        journal.entries.putAll(journalBefore);
        idempotency.keys.clear();
        idempotency.keys.putAll(keysBefore);
        throw e;
      }
    }
  }

  private static final class InMemoryAccounts implements AccountRepository {
    final Map<UUID, Account> byId = new HashMap<>();
    int conflictsToThrow;

    @Override
    public Account insert(Account account) {
      Account stored =
          new Account(
              account.id(),
              account.code(),
              account.name(),
              account.type(),
              account.currency(),
              account.allowNegativeBalance(),
              0,
              0,
              Instant.now());
      byId.put(stored.id(), stored);
      return stored;
    }

    @Override
    public Optional<Account> findById(UUID id) {
      return Optional.ofNullable(byId.get(id));
    }

    @Override
    public Map<UUID, Account> findAllById(Collection<UUID> ids) {
      Map<UUID, Account> found = new HashMap<>();
      ids.stream().filter(byId::containsKey).forEach(id -> found.put(id, byId.get(id)));
      return found;
    }

    @Override
    public void updateBalances(List<Account> updated) {
      if (conflictsToThrow > 0) {
        conflictsToThrow--;
        throw new ConcurrencyConflictException("simulated conflict");
      }
      for (Account account : updated) {
        if (byId.get(account.id()).version() != account.version() - 1) {
          throw new ConcurrencyConflictException("stale version");
        }
        byId.put(account.id(), account);
      }
    }

    @Override
    public List<Account> list(String afterCode, int limit) {
      return byId.values().stream()
          .filter(a -> afterCode == null || a.code().compareTo(afterCode) > 0)
          .sorted((a, b) -> a.code().compareTo(b.code()))
          .limit(limit)
          .toList();
    }
  }

  private static final class InMemoryJournal implements JournalRepository {
    final Map<UUID, JournalEntry> entries = new HashMap<>();

    @Override
    public JournalEntry insert(JournalEntry entry) {
      if (entry.isReversal()
          && entries.values().stream().anyMatch(e -> entry.reversesId().equals(e.reversesId()))) {
        throw new LedgerException.AlreadyReversed(entry.reversesId());
      }
      JournalEntry stored =
          new JournalEntry(
              entry.id(),
              entry.description(),
              entry.reversesId(),
              entry.createdBy(),
              Instant.now(),
              entry.postings());
      entries.put(stored.id(), stored);
      return stored;
    }

    @Override
    public Optional<JournalEntry> findById(UUID id) {
      return Optional.ofNullable(entries.get(id));
    }

    @Override
    public boolean isReversed(UUID id) {
      return entries.values().stream().anyMatch(e -> id.equals(e.reversesId()));
    }

    @Override
    public List<StatementLine> statement(UUID accountId, long after, int limit) {
      return new ArrayList<>();
    }
  }

  private static final class InMemoryIdempotency implements IdempotencyStore {
    final Map<String, StoredKey> keys = new HashMap<>();
    boolean hideNextFind;

    @Override
    public Optional<StoredKey> find(String clientId, String key) {
      if (hideNextFind) {
        hideNextFind = false;
        return Optional.empty();
      }
      return Optional.ofNullable(keys.get(clientId + "\u0000" + key));
    }

    @Override
    public void claim(String clientId, String key, String fingerprint, UUID entryId) {
      if (keys.putIfAbsent(clientId + "\u0000" + key, new StoredKey(fingerprint, entryId))
          != null) {
        throw new IdempotencyKeyTakenException();
      }
    }
  }
}
