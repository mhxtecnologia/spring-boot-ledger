package io.github.mhxtecnologia.ledger.infrastructure.persistence;

import io.github.mhxtecnologia.ledger.application.port.AccountRepository;
import io.github.mhxtecnologia.ledger.application.port.ConcurrencyConflictException;
import io.github.mhxtecnologia.ledger.domain.Account;
import io.github.mhxtecnologia.ledger.domain.AccountType;
import io.github.mhxtecnologia.ledger.domain.LedgerException;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Contas no PostgreSQL, com SQL escrito à mão e lock otimista explícito no UPDATE. */
@Repository
public class JdbcAccountRepository implements AccountRepository {

  private static final String COLUMNS =
      "id, code, name, type, currency, allow_negative_balance, balance, version, created_at";

  private final JdbcClient jdbc;

  public JdbcAccountRepository(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  @Override
  public Account insert(Account account) {
    try {
      OffsetDateTime createdAt =
          jdbc.sql(
                  """
                  INSERT INTO accounts (id, code, name, type, currency, allow_negative_balance)
                  VALUES (:id, :code, :name, :type, :currency, :allowNegative)
                  RETURNING created_at
                  """)
              .param("id", account.id())
              .param("code", account.code())
              .param("name", account.name())
              .param("type", account.type().name())
              .param("currency", account.currency())
              .param("allowNegative", account.allowNegativeBalance())
              .query((rs, row) -> rs.getObject(1, OffsetDateTime.class))
              .single();
      return new Account(
          account.id(),
          account.code(),
          account.name(),
          account.type(),
          account.currency(),
          account.allowNegativeBalance(),
          0,
          0,
          createdAt.toInstant());
    } catch (DuplicateKeyException e) {
      throw new LedgerException.DuplicateAccountCode(account.code());
    }
  }

  @Override
  public Optional<Account> findById(UUID id) {
    return jdbc.sql("SELECT " + COLUMNS + " FROM accounts WHERE id = :id")
        .param("id", id)
        .query(JdbcAccountRepository::map)
        .optional();
  }

  @Override
  public Map<UUID, Account> findAllById(Collection<UUID> ids) {
    if (ids.isEmpty()) {
      return Map.of();
    }
    return jdbc
        .sql("SELECT " + COLUMNS + " FROM accounts WHERE id IN (:ids)")
        .param("ids", List.copyOf(ids))
        .query(JdbcAccountRepository::map)
        .stream()
        .collect(Collectors.toMap(Account::id, Function.identity()));
  }

  @Override
  public void updateBalances(List<Account> accounts) {
    for (Account account : accounts) {
      int updated =
          jdbc.sql(
                  """
                  UPDATE accounts SET balance = :balance, version = :version
                  WHERE id = :id AND version = :previous
                  """)
              .param("balance", account.balance())
              .param("version", account.version())
              .param("id", account.id())
              .param("previous", account.version() - 1)
              .update();
      if (updated != 1) {
        throw new ConcurrencyConflictException(
            "account " + account.code() + " changed concurrently");
      }
    }
  }

  @Override
  public List<Account> list(String afterCode, int limit) {
    if (afterCode == null || afterCode.isEmpty()) {
      return jdbc.sql("SELECT " + COLUMNS + " FROM accounts ORDER BY code LIMIT :limit")
          .param("limit", limit)
          .query(JdbcAccountRepository::map)
          .list();
    }
    return jdbc.sql(
            "SELECT " + COLUMNS + " FROM accounts WHERE code > :after ORDER BY code LIMIT :limit")
        .param("after", afterCode)
        .param("limit", limit)
        .query(JdbcAccountRepository::map)
        .list();
  }

  private static Account map(ResultSet rs, int row) throws SQLException {
    return new Account(
        rs.getObject("id", UUID.class),
        rs.getString("code"),
        rs.getString("name"),
        AccountType.valueOf(rs.getString("type")),
        rs.getString("currency"),
        rs.getBoolean("allow_negative_balance"),
        rs.getLong("balance"),
        rs.getLong("version"),
        rs.getObject("created_at", OffsetDateTime.class).toInstant());
  }
}
