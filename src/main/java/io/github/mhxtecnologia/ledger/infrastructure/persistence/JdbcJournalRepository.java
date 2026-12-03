package io.github.mhxtecnologia.ledger.infrastructure.persistence;

import io.github.mhxtecnologia.ledger.application.StatementLine;
import io.github.mhxtecnologia.ledger.application.port.JournalRepository;
import io.github.mhxtecnologia.ledger.domain.Direction;
import io.github.mhxtecnologia.ledger.domain.JournalEntry;
import io.github.mhxtecnologia.ledger.domain.LedgerException;
import io.github.mhxtecnologia.ledger.domain.Posting;
import java.sql.Types;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Partidas e lançamentos no PostgreSQL. Só INSERT e SELECT: o banco recusa o resto. */
@Repository
public class JdbcJournalRepository implements JournalRepository {

  private final JdbcClient jdbc;

  public JdbcJournalRepository(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  @Override
  public JournalEntry insert(JournalEntry entry) {
    OffsetDateTime createdAt;
    try {
      createdAt =
          jdbc.sql(
                  """
                  INSERT INTO journal_entries (id, description, reverses_id, created_by)
                  VALUES (:id, :description, :reversesId, :createdBy)
                  RETURNING created_at
                  """)
              .param("id", entry.id())
              .param("description", entry.description())
              .param("reversesId", entry.reversesId(), Types.OTHER)
              .param("createdBy", entry.createdBy())
              .query((rs, row) -> rs.getObject(1, OffsetDateTime.class))
              .single();
    } catch (DuplicateKeyException e) {
      if (entry.isReversal()) {
        throw new LedgerException.AlreadyReversed(entry.reversesId());
      }
      throw e;
    }

    for (Posting posting : entry.postings()) {
      jdbc.sql(
              """
              INSERT INTO postings
                (entry_id, account_id, direction, amount, currency, balance_after)
              VALUES (:entryId, :accountId, :direction, :amount, :currency, :balanceAfter)
              """)
          .param("entryId", entry.id())
          .param("accountId", posting.accountId())
          .param("direction", posting.direction().name())
          .param("amount", posting.amount())
          .param("currency", posting.currency())
          .param("balanceAfter", posting.balanceAfter())
          .update();
    }
    return new JournalEntry(
        entry.id(),
        entry.description(),
        entry.reversesId(),
        entry.createdBy(),
        createdAt.toInstant(),
        entry.postings());
  }

  @Override
  public Optional<JournalEntry> findById(UUID id) {
    List<Posting> postings =
        jdbc.sql(
                """
                SELECT account_id, direction, amount, currency, balance_after
                FROM postings WHERE entry_id = :id ORDER BY id
                """)
            .param("id", id)
            .query((rs, row) ->
                new Posting(
                    rs.getObject("account_id", UUID.class),
                    Direction.valueOf(rs.getString("direction")),
                    rs.getLong("amount"),
                    rs.getString("currency"),
                    rs.getLong("balance_after")))
            .list();

    return jdbc.sql(
            """
            SELECT id, description, reverses_id, created_by, created_at
            FROM journal_entries WHERE id = :id
            """)
        .param("id", id)
        .query((rs, row) ->
            new JournalEntry(
                rs.getObject("id", UUID.class),
                rs.getString("description"),
                rs.getObject("reverses_id", UUID.class),
                rs.getString("created_by"),
                rs.getObject("created_at", OffsetDateTime.class).toInstant(),
                postings))
        .optional();
  }

  @Override
  public boolean isReversed(UUID id) {
    return jdbc.sql("SELECT EXISTS (SELECT 1 FROM journal_entries WHERE reverses_id = :id)")
        .param("id", id)
        .query(Boolean.class)
        .single();
  }

  @Override
  public List<StatementLine> statement(UUID accountId, long after, int limit) {
    return jdbc.sql(
            """
            SELECT p.id, p.entry_id, e.description, p.direction, p.amount, p.currency,
                   p.balance_after, e.created_at
            FROM postings p
            JOIN journal_entries e ON e.id = p.entry_id
            WHERE p.account_id = :accountId AND p.id > :after
            ORDER BY p.id
            LIMIT :limit
            """)
        .param("accountId", accountId)
        .param("after", after)
        .param("limit", limit)
        .query((rs, row) ->
            new StatementLine(
                rs.getLong("id"),
                rs.getObject("entry_id", UUID.class),
                rs.getString("description"),
                Direction.valueOf(rs.getString("direction")),
                rs.getLong("amount"),
                rs.getString("currency"),
                rs.getLong("balance_after"),
                rs.getObject("created_at", OffsetDateTime.class).toInstant()))
        .list();
  }
}
