package io.github.mhxtecnologia.ledger.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.groups.Tuple.tuple;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class JournalEntryTest {

  private final Account cash = account("cash", AccountType.ASSET, "BRL", false);
  private final Account equity = account("equity", AccountType.EQUITY, "BRL", false);
  private final Account usd = account("usd-cash", AccountType.ASSET, "USD", false);
  private final Map<UUID, Account> accounts =
      Map.of(cash.id(), cash, equity.id(), equity, usd.id(), usd);

  @Test
  void balancedEntryUpdatesBothAccountsOnTheirNormalSide() {
    JournalEntry.Result result = post(debit(cash, 10_000), credit(equity, 10_000));

    assertThat(result.updatedAccounts())
        .extracting(Account::code, Account::balance, Account::version)
        .containsExactlyInAnyOrder(tuple("cash", 10_000L, 1L), tuple("equity", 10_000L, 1L));
    assertThat(result.entry().postings())
        .extracting(Posting::balanceAfter)
        .containsExactly(10_000L, 10_000L);
  }

  @Test
  void updatedAccountsComeSortedByIdToAvoidDeadlocks() {
    JournalEntry.Result result = post(credit(equity, 5), debit(cash, 5));

    assertThat(result.updatedAccounts())
        .extracting(Account::id)
        .isSortedAccordingTo(UUID::compareTo);
  }

  @Test
  void rejectsAnEntryWhoseDebitsAndCreditsDiffer() {
    assertThatThrownBy(() -> post(debit(cash, 100), credit(equity, 99)))
        .isInstanceOf(LedgerException.Unbalanced.class)
        .hasMessageContaining("BRL");
  }

  @Test
  void eachCurrencyMustBalanceOnItsOwn() {
    Account usdEquity = account("usd-equity", AccountType.EQUITY, "USD", false);
    Map<UUID, Account> all =
        Map.of(cash.id(), cash, equity.id(), equity, usd.id(), usd, usdEquity.id(), usdEquity);

    JournalEntry.Result ok =
        JournalEntry.post(
            UuidV7.next(),
            "two currencies",
            null,
            "test",
            List.of(debit(cash, 50), credit(equity, 50), debit(usd, 7), credit(usdEquity, 7)),
            all);
    assertThat(ok.updatedAccounts()).hasSize(4);

    assertThatThrownBy(() ->
            JournalEntry.post(
                UuidV7.next(),
                "mixed",
                null,
                "test",
                List.of(debit(cash, 50), credit(usdEquity, 50)),
                all))
        .isInstanceOf(LedgerException.Unbalanced.class);
  }

  @Test
  void rejectsALineInAnotherCurrencyThanTheAccount() {
    PostingLine wrong = new PostingLine(cash.id(), Direction.DEBIT, 10, "USD");

    assertThatThrownBy(() -> post(wrong, credit(equity, 10)))
        .isInstanceOf(LedgerException.CurrencyMismatch.class);
  }

  @Test
  void rejectsAnEntryThatWouldOverdrawAnAccount() {
    assertThatThrownBy(() -> post(credit(cash, 1), debit(equity, 1)))
        .isInstanceOf(LedgerException.InsufficientFunds.class);
  }

  @Test
  void allowsNegativeBalanceWhenTheAccountPermitsIt() {
    Account overdraft = account("overdraft", AccountType.ASSET, "BRL", true);
    JournalEntry.Result result =
        JournalEntry.post(
            UuidV7.next(),
            "overdraft",
            null,
            "test",
            List.of(credit(overdraft, 30), debit(cash, 30)),
            Map.of(overdraft.id(), overdraft, cash.id(), cash));

    assertThat(result.updatedAccounts())
        .filteredOn(a -> a.code().equals("overdraft"))
        .singleElement()
        .extracting(Account::balance)
        .isEqualTo(-30L);
  }

  @Test
  void rejectsMalformedEntries() {
    assertThatThrownBy(() -> post(debit(cash, 1))).isInstanceOf(LedgerException.InvalidEntry.class);
    assertThatThrownBy(() -> post(debit(cash, 0), credit(equity, 0)))
        .isInstanceOf(LedgerException.InvalidEntry.class);
    assertThatThrownBy(() -> post(debit(cash, 1), credit(cash, 1)))
        .isInstanceOf(LedgerException.InvalidEntry.class)
        .hasMessageContaining("more than once");
    assertThatThrownBy(() ->
            JournalEntry.post(
                UuidV7.next(),
                " ",
                null,
                "test",
                List.of(debit(cash, 1), credit(equity, 1)),
                accounts))
        .isInstanceOf(LedgerException.InvalidEntry.class);
  }

  @Test
  void rejectsUnknownAccounts() {
    PostingLine ghost = new PostingLine(UUID.randomUUID(), Direction.DEBIT, 1, "BRL");

    assertThatThrownBy(() -> post(ghost, credit(equity, 1)))
        .isInstanceOf(LedgerException.AccountNotFound.class);
  }

  @Test
  void rejectsTotalsThatOverflow() {
    Account big = account("big", AccountType.ASSET, "BRL", true);
    Map<UUID, Account> all = Map.of(big.id(), big, cash.id(), cash, equity.id(), equity);

    assertThatThrownBy(() ->
            JournalEntry.post(
                UuidV7.next(),
                "overflow",
                null,
                "test",
                List.of(debit(cash, Long.MAX_VALUE), debit(big, 1), credit(equity, Long.MAX_VALUE)),
                all))
        .isInstanceOf(ArithmeticException.class);
  }

  @Test
  void reversalLinesFlipEveryPostingAndCannotBeReversedAgain() {
    JournalEntry original = post(debit(cash, 40), credit(equity, 40)).entry();

    List<PostingLine> lines = original.reversalLines();
    assertThat(lines)
        .extracting(PostingLine::direction)
        .containsExactly(Direction.CREDIT, Direction.DEBIT);

    JournalEntry reversal =
        new JournalEntry(UuidV7.next(), "undo", original.id(), "test", null, original.postings());
    assertThatThrownBy(reversal::reversalLines).isInstanceOf(LedgerException.InvalidEntry.class);
  }

  private JournalEntry.Result post(PostingLine... lines) {
    return JournalEntry.post(UuidV7.next(), "test entry", null, "test", List.of(lines), accounts);
  }

  private static PostingLine debit(Account account, long amount) {
    return new PostingLine(account.id(), Direction.DEBIT, amount, account.currency());
  }

  private static PostingLine credit(Account account, long amount) {
    return new PostingLine(account.id(), Direction.CREDIT, amount, account.currency());
  }

  static Account account(String code, AccountType type, String currency, boolean negative) {
    return Account.open(UuidV7.next(), code, code, type, currency, negative);
  }
}
