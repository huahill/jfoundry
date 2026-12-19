package io.huahill.jfoundry.test.archunit;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.EvaluationResult;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/// Proves the package scope of the framework module rules with annotated, unannotated, and leaking fixtures.
class FrameworkModuleRulesScopeTest {

    private final ClassFileImporter importer = new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_JARS);

    @Test
    void adapterPackageRootsBeyondInfrastructureMustDeclareTheInfrastructureRing() {
        JavaClasses classes = importer.importPackages(
                "io.huahill.jfoundry.http.selftest",
                "io.huahill.jfoundry.web.selftest",
                "io.huahill.jfoundry.webmvc.selftest",
                "io.huahill.jfoundry.problem.selftest",
                "io.huahill.jfoundry.infrastructure.selftest");

        assertThat(violations(FrameworkModuleRules.infrastructure_packages_should_be_onion_infrastructure_ring, classes))
                .contains("UnannotatedHttpAdapter")
                .contains("UnannotatedWebAdapter")
                .contains("UnannotatedWebMvcAdapter")
                .contains("UnannotatedProblemMapper")
                .contains("UnannotatedInfrastructureAdapter")
                .doesNotContain("AnnotatedWebAdapter");
    }

    @Test
    void adaptersMustNotDependOnSpringBootAutoconfiguration() {
        JavaClasses classes = importer.importPackages(
                "io.huahill.jfoundry.web.selftest",
                "io.huahill.jfoundry.autoconfigure.selftest");

        assertThat(violations(FrameworkModuleRules.infrastructure_must_not_depend_on_spring_autoconfigure, classes))
                .contains("AutoconfigureDependentWebAdapter");
    }

    @Test
    void domainPrimitivesCannotDependOnOptionalCapabilities() {
        var classes = importer.importPackages("io.huahill.jfoundry.domain.selftest");
        assertThat(violations(FrameworkArchitectureSelfTest.primitivesMustNotDependOnCapabilities, classes))
                .contains("LeakingPrimitive", "StateMachine");
    }

    @Test
    void domainCodeMustNotDependOnAdapterOrBuildTimePackages() {
        JavaClasses classes = importer.importPackages(
                "io.huahill.jfoundry.domain.selftest",
                "io.huahill.jfoundry.http.selftest",
                "io.huahill.jfoundry.quarkus.selftest");

        assertThat(violations(FrameworkModuleRules.domain_must_not_depend_on_outer_layers, classes))
                .contains("DomainLayerLeak")
                .contains("UnannotatedHttpAdapter")
                .contains("BuildTimeFixture");
    }

    @Test
    void applicationCodeMustNotDependOnAdapterOrBuildTimePackages() {
        JavaClasses classes = importer.importPackages(
                "io.huahill.jfoundry.application.selftest",
                "io.huahill.jfoundry.problem.selftest",
                "io.huahill.jfoundry.quarkus.selftest");

        assertThat(violations(FrameworkModuleRules.application_must_not_depend_on_outer_layers, classes))
                .contains("ApplicationLayerLeak")
                .contains("UnannotatedProblemMapper")
                .contains("BuildTimeFixture");
    }

    private static String violations(ArchRule rule, JavaClasses classes) {
        EvaluationResult result = rule.evaluate(classes);
        assertThat(result.hasViolation()).as(rule.getDescription()).isTrue();
        return result.getFailureReport().toString();
    }
}
