package io.github.mhxtecnologia.ledger.architecture;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.library.Architectures.layeredArchitecture;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

/**
 * As fronteiras da arquitetura hexagonal, verificadas a cada build: o domínio não depende de nada,
 * a aplicação só do domínio, e o framework fica nas bordas.
 */
@AnalyzeClasses(
    packages = "io.github.mhxtecnologia.ledger",
    importOptions = ImportOption.DoNotIncludeTests.class)
class ArchitectureTest {

  private static final String ROOT = "io.github.mhxtecnologia.ledger";

  @ArchTest
  static final ArchRule layers =
      layeredArchitecture()
          .consideringOnlyDependenciesInLayers()
          .layer("Domain")
          .definedBy(ROOT + ".domain..")
          .layer("Application")
          .definedBy(ROOT + ".application..")
          .layer("Infrastructure")
          .definedBy(ROOT + ".infrastructure..")
          .layer("Web")
          .definedBy(ROOT + ".web..")
          .whereLayer("Web")
          .mayNotBeAccessedByAnyLayer()
          .whereLayer("Infrastructure")
          .mayNotBeAccessedByAnyLayer()
          .whereLayer("Application")
          .mayOnlyBeAccessedByLayers("Infrastructure", "Web")
          .whereLayer("Domain")
          .mayOnlyBeAccessedByLayers("Application", "Infrastructure", "Web");

  @ArchTest
  static final ArchRule domainAndApplicationAreFrameworkFree =
      noClasses()
          .that()
          .resideInAnyPackage(ROOT + ".domain..", ROOT + ".application..")
          .should()
          .dependOnClassesThat()
          .resideInAnyPackage("org.springframework..", "jakarta..", "java.sql..")
          .because("business rules must not depend on the framework or on JDBC");

  @ArchTest
  static final ArchRule webDoesNotTouchPersistence =
      noClasses()
          .that()
          .resideInAPackage(ROOT + ".web..")
          .should()
          .dependOnClassesThat()
          .resideInAPackage(ROOT + ".infrastructure.persistence..")
          .because("controllers talk to use cases, never to repositories");
}
