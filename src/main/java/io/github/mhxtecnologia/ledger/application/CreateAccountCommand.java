package io.github.mhxtecnologia.ledger.application;

import io.github.mhxtecnologia.ledger.domain.AccountType;

/** Pedido de abertura de conta. */
public record CreateAccountCommand(
    String code, String name, AccountType type, String currency, boolean allowNegativeBalance) {}
