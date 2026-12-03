package io.github.mhxtecnologia.ledger.application.port;

import io.github.mhxtecnologia.ledger.domain.Account;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Persistência das contas. */
public interface AccountRepository {

  /**
   * Grava uma conta nova.
   *
   * @throws io.github.mhxtecnologia.ledger.domain.LedgerException.DuplicateAccountCode se o código
   *     já existir
   */
  Account insert(Account account);

  Optional<Account> findById(UUID id);

  /** Carrega várias contas de uma vez; as que não existem simplesmente não aparecem no mapa. */
  Map<UUID, Account> findAllById(Collection<UUID> ids);

  /**
   * Grava os novos saldos com lock otimista: cada conta só é atualizada se a versão no banco ainda
   * for a anterior à da instância recebida.
   *
   * @throws ConcurrencyConflictException se outra transação alterou alguma das contas antes
   */
  void updateBalances(List<Account> accounts);

  /** Página de contas ordenada pelo código, a partir do código seguinte a {@code afterCode}. */
  List<Account> list(String afterCode, int limit);
}
