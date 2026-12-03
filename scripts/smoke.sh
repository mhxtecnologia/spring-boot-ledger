#!/usr/bin/env bash
# Teste de fumaça contra o ambiente do docker compose: tokens reais do Keycloak, contas,
# uma partida, a repetição idempotente, o estorno e as recusas por escopo.
set -euo pipefail

API="${API:-http://localhost:8080/api/v1}"
TOKEN_URL="${TOKEN_URL:-http://localhost:8081/realms/ledger/protocol/openid-connect/token}"
RUN="$(date +%s)"

fail() { echo "FAIL: $*" >&2; exit 1; }

token() {
  curl -fsS -X POST "$TOKEN_URL" \
    -d grant_type=client_credentials -d "client_id=$1" -d "client_secret=$2" | jq -r .access_token
}

# Faz a chamada e imprime "<status> <corpo>".
call() {
  local method=$1 path=$2 tok=$3 body=${4:-} key=${5:-}
  local args=(-sS -o /tmp/smoke-body -w '%{http_code}' -X "$method" "$API$path"
    -H "Authorization: Bearer $tok" -H 'Content-Type: application/json')
  [ -n "$key" ] && args+=(-H "Idempotency-Key: $key")
  [ -n "$body" ] && args+=(-d "$body")
  local status
  status=$(curl "${args[@]}")
  echo "$status $(cat /tmp/smoke-body)"
}

expect() {
  local want=$1 got=$2 what=$3
  [ "${got%% *}" = "$want" ] || fail "$what: expected $want, got $got"
  echo "ok  $what ($want)"
}

ADMIN=$(token ledger-admin ledger-admin-dev-secret)
TELLER=$(token ledger-teller ledger-teller-dev-secret)
AUDITOR=$(token ledger-auditor ledger-auditor-dev-secret)

res=$(call POST /accounts "$ADMIN" \
  "{\"code\":\"cash-$RUN\",\"name\":\"Cash\",\"type\":\"ASSET\",\"currency\":\"BRL\"}")
expect 201 "$res" "admin opens an asset account"
CASH=$(echo "${res#* }" | jq -r .id)

res=$(call POST /accounts "$ADMIN" \
  "{\"code\":\"equity-$RUN\",\"name\":\"Owner equity\",\"type\":\"EQUITY\",\"currency\":\"BRL\"}")
expect 201 "$res" "admin opens an equity account"
EQUITY=$(echo "${res#* }" | jq -r .id)

res=$(call POST /accounts "$TELLER" \
  "{\"code\":\"x-$RUN\",\"name\":\"X\",\"type\":\"ASSET\",\"currency\":\"BRL\"}")
expect 403 "$res" "teller cannot open accounts"

ENTRY="{\"description\":\"Initial capital\",\"postings\":[
  {\"accountId\":\"$CASH\",\"direction\":\"DEBIT\",\"amount\":100000,\"currency\":\"BRL\"},
  {\"accountId\":\"$EQUITY\",\"direction\":\"CREDIT\",\"amount\":100000,\"currency\":\"BRL\"}]}"

res=$(call POST /journal-entries "$TELLER" "$ENTRY" "capital-$RUN")
expect 201 "$res" "teller posts a balanced entry"
ENTRY_ID=$(echo "${res#* }" | jq -r .id)

res=$(call POST /journal-entries "$TELLER" "$ENTRY" "capital-$RUN")
expect 201 "$res" "same Idempotency-Key replays"
[ "$(echo "${res#* }" | jq -r .id)" = "$ENTRY_ID" ] || fail "replay returned another entry"

res=$(call POST /journal-entries "$AUDITOR" "$ENTRY" "auditor-$RUN")
expect 403 "$res" "auditor cannot post"

res=$(call GET "/accounts/$CASH" "$AUDITOR")
expect 200 "$res" "auditor reads the balance"
[ "$(echo "${res#* }" | jq -r .balance)" = "100000" ] || fail "cash balance is not 100000"

res=$(call POST "/journal-entries/$ENTRY_ID/reversal" "$TELLER" '{}' "reverse-$RUN")
expect 201 "$res" "teller reverses the entry"

res=$(call GET "/accounts/$CASH/postings" "$AUDITOR")
expect 200 "$res" "statement lists both postings"
[ "$(echo "${res#* }" | jq '.items | length')" = "2" ] || fail "statement should have 2 lines"
[ "$(echo "${res#* }" | jq '.items[-1].balanceAfter')" = "0" ] || fail "balance after reversal"

status=$(curl -s -o /dev/null -w '%{http_code}' "$API/accounts/$CASH")
[ "$status" = "401" ] || fail "request without token: expected 401, got $status"
echo "ok  request without token (401)"

echo "smoke test passed"
