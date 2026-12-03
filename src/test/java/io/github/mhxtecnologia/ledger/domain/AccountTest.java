package io.github.mhxtecnologia.ledger.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class AccountTest {

  @ParameterizedTest
  @CsvSource({
    "ASSET, DEBIT, 10",
    "ASSET, CREDIT, -10",
    "EXPENSE, DEBIT, 10",
    "LIABILITY, CREDIT, 10",
    "LIABILITY, DEBIT, -10",
    "EQUITY, CREDIT, 10",
    "REVENUE, DEBIT, -10",
  })
  void balanceGrowsOnTheNormalSideOfEachType(AccountType type, Direction side, long expected) {
    Account account = Account.open(UuidV7.next(), "acc", "Account", type, "BRL", true);

    Account updated = account.apply(side, 10);

    assertThat(updated.balance()).isEqualTo(expected);
    assertThat(updated.version()).isEqualTo(account.version() + 1);
  }

  @ParameterizedTest
  @ValueSource(strings = {"", "Upper", "with space", "-starts-with-dash"})
  void rejectsInvalidCodes(String code) {
    assertThatThrownBy(
            () -> Account.open(UuidV7.next(), code, "Name", AccountType.ASSET, "BRL", false))
        .isInstanceOf(LedgerException.InvalidEntry.class);
  }

  @ParameterizedTest
  @ValueSource(strings = {"", "BR", "brl", "XYZ1", "ZZZ"})
  void rejectsInvalidCurrencies(String currency) {
    assertThatThrownBy(
            () -> Account.open(UuidV7.next(), "acc", "Name", AccountType.ASSET, currency, false))
        .isInstanceOf(LedgerException.InvalidEntry.class);
  }
}
