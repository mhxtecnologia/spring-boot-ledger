package io.github.mhxtecnologia.ledger.infrastructure.persistence;

import io.github.mhxtecnologia.ledger.application.port.UnitOfWork;
import java.util.function.Supplier;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/** Unidade de trabalho sobre o {@link TransactionTemplate} do Spring. */
@Component
public class TransactionTemplateUnitOfWork implements UnitOfWork {

  private final TransactionTemplate transactions;

  public TransactionTemplateUnitOfWork(TransactionTemplate transactions) {
    this.transactions = transactions;
  }

  @Override
  public <T> T inTransaction(Supplier<T> work) {
    return transactions.execute(status -> work.get());
  }
}
