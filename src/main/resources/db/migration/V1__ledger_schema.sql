-- Esquema inicial do razão: contas, partidas, lançamentos e chaves de idempotência.
-- Valores sempre em unidades mínimas da moeda (centavos), em BIGINT: nada de ponto flutuante.

CREATE TABLE accounts (
    id                     UUID PRIMARY KEY,
    code                   VARCHAR(64)  NOT NULL UNIQUE,
    name                   VARCHAR(200) NOT NULL,
    type                   VARCHAR(16)  NOT NULL
        CHECK (type IN ('ASSET', 'EXPENSE', 'LIABILITY', 'EQUITY', 'REVENUE')),
    currency               CHAR(3)      NOT NULL,
    allow_negative_balance BOOLEAN      NOT NULL DEFAULT FALSE,
    balance                BIGINT       NOT NULL DEFAULT 0,
    -- Versão para o lock otimista: todo UPDATE confere a anterior e grava a seguinte.
    version                BIGINT       NOT NULL DEFAULT 0,
    created_at             TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CHECK (allow_negative_balance OR balance >= 0)
);

CREATE TABLE journal_entries (
    id          UUID PRIMARY KEY,
    description VARCHAR(500) NOT NULL,
    -- UNIQUE garante no banco que uma partida tem no máximo um estorno.
    reverses_id UUID UNIQUE REFERENCES journal_entries (id),
    created_by  VARCHAR(255) NOT NULL,
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE TABLE postings (
    -- A sequência dá a ordem de gravação e serve de cursor do extrato.
    id            BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    entry_id      UUID        NOT NULL REFERENCES journal_entries (id),
    account_id    UUID        NOT NULL REFERENCES accounts (id),
    direction     VARCHAR(6)  NOT NULL CHECK (direction IN ('DEBIT', 'CREDIT')),
    amount        BIGINT      NOT NULL CHECK (amount > 0),
    currency      CHAR(3)     NOT NULL,
    balance_after BIGINT      NOT NULL,
    UNIQUE (entry_id, account_id)
);

CREATE INDEX postings_account_id_idx ON postings (account_id, id);

CREATE TABLE idempotency_keys (
    client_id   VARCHAR(255) NOT NULL,
    idem_key    VARCHAR(128) NOT NULL,
    fingerprint CHAR(64)     NOT NULL,
    -- Adiada para o commit: a chave é reservada antes de a partida existir.
    entry_id    UUID         NOT NULL
        REFERENCES journal_entries (id) DEFERRABLE INITIALLY DEFERRED,
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT now(),
    PRIMARY KEY (client_id, idem_key)
);

-- Defesa em profundidade: mesmo que um bug na aplicação grave uma partida torta, o banco
-- recusa o commit se débitos e créditos não fecharem em cada moeda. É uma constraint trigger
-- adiada, então ela olha a partida inteira, depois de todos os lançamentos gravados.
CREATE FUNCTION check_entry_balanced() RETURNS trigger
LANGUAGE plpgsql AS
$$
DECLARE
    unbalanced TEXT;
BEGIN
    SELECT currency INTO unbalanced
    FROM postings
    WHERE entry_id = NEW.entry_id
    GROUP BY currency
    HAVING sum(CASE direction WHEN 'DEBIT' THEN amount ELSE -amount END) <> 0
    LIMIT 1;

    IF unbalanced IS NOT NULL THEN
        RAISE EXCEPTION 'journal entry % does not balance in %', NEW.entry_id, unbalanced
            USING ERRCODE = 'check_violation';
    END IF;
    RETURN NULL;
END;
$$;

CREATE CONSTRAINT TRIGGER postings_balanced
    AFTER INSERT ON postings
    DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW EXECUTE FUNCTION check_entry_balanced();

-- O razão só cresce: partidas e lançamentos gravados não se alteram nem se apagam.
-- Um erro se corrige com um estorno.
CREATE FUNCTION reject_ledger_mutation() RETURNS trigger
LANGUAGE plpgsql AS
$$
BEGIN
    RAISE EXCEPTION '% is append-only', TG_TABLE_NAME
        USING ERRCODE = 'insufficient_privilege';
END;
$$;

CREATE TRIGGER journal_entries_append_only
    BEFORE UPDATE OR DELETE ON journal_entries
    FOR EACH ROW EXECUTE FUNCTION reject_ledger_mutation();

CREATE TRIGGER postings_append_only
    BEFORE UPDATE OR DELETE ON postings
    FOR EACH ROW EXECUTE FUNCTION reject_ledger_mutation();
