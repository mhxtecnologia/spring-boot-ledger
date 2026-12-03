package io.github.mhxtecnologia.ledger.infrastructure.persistence;

import io.github.mhxtecnologia.ledger.application.port.IdempotencyKeyTakenException;
import io.github.mhxtecnologia.ledger.application.port.IdempotencyStore;
import java.util.Optional;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Chaves de idempotência no PostgreSQL; a chave primária composta é a trava. */
@Repository
public class JdbcIdempotencyStore implements IdempotencyStore {

  private final JdbcClient jdbc;

  public JdbcIdempotencyStore(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  @Override
  public Optional<StoredKey> find(String clientId, String key) {
    return jdbc.sql(
            """
            SELECT fingerprint, entry_id FROM idempotency_keys
            WHERE client_id = :clientId AND idem_key = :key
            """)
        .param("clientId", clientId)
        .param("key", key)
        .query((rs, row) ->
            new StoredKey(rs.getString("fingerprint"), rs.getObject("entry_id", UUID.class)))
        .optional();
  }

  @Override
  public void claim(String clientId, String key, String fingerprint, UUID entryId) {
    try {
      jdbc.sql(
              """
              INSERT INTO idempotency_keys (client_id, idem_key, fingerprint, entry_id)
              VALUES (:clientId, :key, :fingerprint, :entryId)
              """)
          .param("clientId", clientId)
          .param("key", key)
          .param("fingerprint", fingerprint)
          .param("entryId", entryId)
          .update();
    } catch (DuplicateKeyException e) {
      throw new IdempotencyKeyTakenException();
    }
  }
}
