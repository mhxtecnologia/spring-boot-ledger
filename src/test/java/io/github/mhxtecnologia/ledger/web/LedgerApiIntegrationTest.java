package io.github.mhxtecnologia.ledger.web;

import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import io.github.mhxtecnologia.ledger.IntegrationTest;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/** A API de ponta a ponta: HTTP, segurança, regras, SQL e as travas do banco. */
class LedgerApiIntegrationTest extends IntegrationTest {

  private static final RequestPostProcessor ADMIN = client("admin", "read", "write", "admin");
  private static final RequestPostProcessor TELLER = client("teller", "read", "write");
  private static final RequestPostProcessor AUDITOR = client("auditor", "read");

  @Autowired private MockMvc mvc;

  private String suffix;
  private String cash;
  private String equity;

  @BeforeEach
  void openAccounts() throws Exception {
    suffix = UUID.randomUUID().toString().substring(0, 8);
    cash = openAccount("cash-" + suffix, "ASSET", "BRL");
    equity = openAccount("equity-" + suffix, "EQUITY", "BRL");
  }

  @Test
  void postsAnEntryAndExposesBalancesAndStatement() throws Exception {
    postEntry(TELLER, key(), entry("Initial capital", cash, equity, 100_000))
        .andExpect(status().isCreated())
        .andExpect(header().string("Idempotent-Replayed", "false"))
        .andExpect(header().exists("Location"))
        .andExpect(jsonPath("$.createdBy").value("teller"))
        .andExpect(jsonPath("$.postings", hasSize(2)))
        .andExpect(jsonPath("$.postings[0].balanceAfter").value(100_000));

    mvc.perform(get("/api/v1/accounts/{id}", cash).with(AUDITOR))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.balance").value(100_000));

    mvc.perform(get("/api/v1/accounts/{id}/postings", equity).with(AUDITOR))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.items", hasSize(1)))
        .andExpect(jsonPath("$.items[0].direction").value("CREDIT"))
        .andExpect(jsonPath("$.items[0].description").value("Initial capital"));
  }

  @Test
  void replaysTheSameEntryForTheSameIdempotencyKey() throws Exception {
    String key = key();
    String body = entry("Capital", cash, equity, 500);
    String firstId = idOf(postEntry(TELLER, key, body).andExpect(status().isCreated()));

    postEntry(TELLER, key, body)
        .andExpect(status().isCreated())
        .andExpect(header().string("Idempotent-Replayed", "true"))
        .andExpect(jsonPath("$.id").value(firstId));

    postEntry(TELLER, key, entry("Capital", cash, equity, 501))
        .andExpect(status().is(422))
        .andExpect(jsonPath("$.code").value("idempotency_key_reused"));

    mvc.perform(get("/api/v1/accounts/{id}", cash).with(AUDITOR))
        .andExpect(jsonPath("$.balance").value(500));
  }

  @Test
  void rejectsBusinessRuleViolationsWithProblemDetails() throws Exception {
    postEntry(TELLER, key(), entry("Overdraw", equity, cash, 1))
        .andExpect(status().is(422))
        .andExpect(header().string("Content-Type", "application/problem+json"))
        .andExpect(jsonPath("$.code").value("insufficient_funds"));

    String unbalanced =
        """
        {"description":"Broken","postings":[
          {"accountId":"%s","direction":"DEBIT","amount":10,"currency":"BRL"},
          {"accountId":"%s","direction":"CREDIT","amount":9,"currency":"BRL"}]}
        """
            .formatted(cash, equity);
    postEntry(TELLER, key(), unbalanced)
        .andExpect(status().is(422))
        .andExpect(jsonPath("$.code").value("unbalanced_entry"));

    String unknown = entry("Ghost", UUID.randomUUID().toString(), equity, 1);
    postEntry(TELLER, key(), unknown)
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("account_not_found"));
  }

  @Test
  void rejectsMalformedRequests() throws Exception {
    postEntry(TELLER, null, entry("No key", cash, equity, 1))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("invalid_idempotency_key"));

    postEntry(TELLER, key(), "{\"description\":\"x\",\"postings\":[]}")
        .andExpect(status().isBadRequest());

    String negative = entry("Negative", cash, equity, 1).replace("\"amount\":1", "\"amount\":-1");
    postEntry(TELLER, key(), negative).andExpect(status().isBadRequest());
  }

  @Test
  void reversesAnEntryOnce() throws Exception {
    String original = idOf(postEntry(TELLER, key(), entry("Sale", cash, equity, 2_500)));

    mvc.perform(
            post("/api/v1/journal-entries/{id}/reversal", original)
                .with(TELLER)
                .header("Idempotency-Key", key()))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.reversesId").value(original))
        .andExpect(jsonPath("$.description").value("Reversal of Sale"));

    mvc.perform(
            post("/api/v1/journal-entries/{id}/reversal", original)
                .with(TELLER)
                .header("Idempotency-Key", key()))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("already_reversed"));

    mvc.perform(get("/api/v1/accounts/{id}", cash).with(AUDITOR))
        .andExpect(jsonPath("$.balance").value(0));
  }

  @Test
  void enforcesScopesPerOperation() throws Exception {
    mvc.perform(get("/api/v1/accounts/{id}", cash)).andExpect(status().isUnauthorized());

    mvc.perform(
            post("/api/v1/accounts")
                .with(TELLER)
                .contentType(MediaType.APPLICATION_JSON)
                .content(accountJson("x-" + suffix, "ASSET", "BRL")))
        .andExpect(status().isForbidden());

    postEntry(AUDITOR, key(), entry("Nope", cash, equity, 1)).andExpect(status().isForbidden());

    mvc.perform(get("/api/v1/accounts/{id}", cash).with(client("nobody")))
        .andExpect(status().isForbidden());
  }

  @Test
  void rejectsDuplicateAccountCodes() throws Exception {
    mvc.perform(
            post("/api/v1/accounts")
                .with(ADMIN)
                .contentType(MediaType.APPLICATION_JSON)
                .content(accountJson("cash-" + suffix, "ASSET", "BRL")))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("duplicate_account_code"));
  }

  @Test
  void paginatesTheStatementWithACursor() throws Exception {
    for (int i = 1; i <= 3; i++) {
      postEntry(TELLER, key(), entry("Deposit " + i, cash, equity, i))
          .andExpect(status().isCreated());
    }

    ResultActions first =
        mvc.perform(get("/api/v1/accounts/{id}/postings", cash).param("limit", "2").with(AUDITOR))
            .andExpect(jsonPath("$.items", hasSize(2)))
            .andExpect(jsonPath("$.items[1].balanceAfter").value(3));
    String cursor =
        JsonPath.read(first.andReturn().getResponse().getContentAsString(), "$.nextCursor");

    mvc.perform(
            get("/api/v1/accounts/{id}/postings", cash)
                .param("limit", "2")
                .param("after", cursor)
                .with(AUDITOR))
        .andExpect(jsonPath("$.items", hasSize(1)))
        .andExpect(jsonPath("$.items[0].balanceAfter").value(6))
        .andExpect(jsonPath("$.nextCursor").value(nullValue()));
  }

  @Test
  void healthIsPublic() throws Exception {
    mvc.perform(get("/actuator/health/readiness")).andExpect(status().isOk());
  }

  private String openAccount(String code, String type, String currency) throws Exception {
    return idOf(
        mvc.perform(
                post("/api/v1/accounts")
                    .with(ADMIN)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(accountJson(code, type, currency)))
            .andExpect(status().isCreated()));
  }

  private ResultActions postEntry(RequestPostProcessor caller, String key, String body)
      throws Exception {
    var request =
        post("/api/v1/journal-entries")
            .with(caller)
            .contentType(MediaType.APPLICATION_JSON)
            .content(body);
    if (key != null) {
      request.header("Idempotency-Key", key);
    }
    return mvc.perform(request);
  }

  private static String idOf(ResultActions result) throws Exception {
    return JsonPath.read(result.andReturn().getResponse().getContentAsString(), "$.id");
  }

  private static String key() {
    return "test-" + UUID.randomUUID();
  }

  private static String accountJson(String code, String type, String currency) {
    return """
    {"code":"%s","name":"%s","type":"%s","currency":"%s"}
    """
        .formatted(code, code, type, currency);
  }

  /** Partida simples: debita a primeira conta e credita a segunda. */
  static String entry(String description, String debit, String credit, long amount) {
    return """
    {"description":"%s","postings":[
      {"accountId":"%s","direction":"DEBIT","amount":%d,"currency":"BRL"},
      {"accountId":"%s","direction":"CREDIT","amount":%d,"currency":"BRL"}]}
    """
        .formatted(description, debit, amount, credit, amount);
  }
}
