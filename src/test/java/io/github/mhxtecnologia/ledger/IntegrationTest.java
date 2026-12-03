package io.github.mhxtecnologia.ledger;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;

import java.util.Arrays;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * Base dos testes de integração: a aplicação inteira contra um PostgreSQL real em contêiner. Todas
 * as classes usam a mesma configuração, então o Spring reaproveita um único contexto e um único
 * banco entre elas.
 */
@SpringBootTest(properties = "ledger.posting.max-attempts=40")
@AutoConfigureMockMvc
@Import(IntegrationTest.Containers.class)
public abstract class IntegrationTest {

  @TestConfiguration(proxyBeanMethods = false)
  static class Containers {

    @Bean
    @ServiceConnection
    PostgreSQLContainer postgres() {
      return new PostgreSQLContainer("postgres:18.4-alpine");
    }
  }

  /** Um cliente autenticado com os escopos dados, como o token do Keycloak entregaria. */
  protected static RequestPostProcessor client(String subject, String... scopes) {
    return jwt()
        .jwt(token -> token.subject(subject))
        .authorities(
            Arrays.stream(scopes)
                .map(scope -> new SimpleGrantedAuthority("SCOPE_ledger:" + scope))
                .toArray(GrantedAuthority[]::new));
  }
}
