package io.github.mhxtecnologia.ledger.application.port;

import java.util.function.Supplier;

/** Executa um trecho numa transação de banco: tudo é gravado, ou nada é. */
public interface UnitOfWork {

  <T> T inTransaction(Supplier<T> work);
}
