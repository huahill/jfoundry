package io.huahill.jfoundry.test.archunit;

import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.lang.ArchRule;
import org.jmolecules.archunit.HexagonalVerificationOptions;
import org.jmolecules.archunit.JMoleculesArchitectureRules;
import org.jmolecules.archunit.OnionVerificationOptions;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.function.Function;
import java.util.stream.Stream;

import static com.tngtech.archunit.core.domain.JavaClass.Predicates.resideOutsideOfPackage;
import static org.assertj.core.api.Assertions.assertThat;

class ArchitecturalUnitRulesTest {

    private static final String FIXTURES =
            "io.huahill.jfoundry.test.archunit.fixture.architecturalunits.";
    private static final DescribedPredicate<JavaClass> WITHOUT_WIRING = resideOutsideOfPackage("..boot..");
    private static final DescribedPredicate<JavaClass> WITHOUT_MODELS =
            resideOutsideOfPackage("..application.command..")
                    .and(resideOutsideOfPackage("..application.result.."));

    @ParameterizedTest
    @MethodSource("styles")
    void defaultRulesReportOnlyWiringAndAllowAUnitToReferOutside(Style style) {
        var result = style.defaults().evaluate(classes(style, "wiring"));

        assertThat(result.hasViolation()).isTrue();
        assertThat(result.getFailureReport().getDetails())
                .allSatisfy(detail -> assertThat(detail).contains(".boot.Wiring"));
    }

    @ParameterizedTest
    @MethodSource("styles")
    void boundaryScopeExcludesWiringWithoutRemovingUnits(Style style) {
        style.split().apply(WITHOUT_WIRING).check(classes(style, "wiring"));
    }

    @ParameterizedTest
    @MethodSource("styles")
    void excludedWiringStillHasRoleChecksAndTheRemainingBoundaryStillApplies(Style style) {
        var details = style.split().apply(WITHOUT_WIRING)
                .evaluate(classes(style, "residual")).getFailureReport().getDetails();

        assertThat(details).hasSize(2);
        assertThat(details).anySatisfy(detail -> assertThat(detail).contains(".boot.Miswired", ".order.Target"));
        assertThat(details).anySatisfy(detail -> assertThat(detail).contains(".inventory.Caller", ".order.Contract"));
    }

    @ParameterizedTest
    @MethodSource("styles")
    void signatureRecordsNeedAnExplicitBoundaryExclusion(Style style) {
        JavaClasses classes = classes(style, "portmodels");
        var details = style.split().apply(WITHOUT_WIRING).evaluate(classes).getFailureReport().getDetails();

        assertThat(details).isNotEmpty();
        assertThat(details).anySatisfy(detail -> assertThat(detail).contains(".inventory.Caller", ".application.command.Command"));
        assertThat(details).anySatisfy(detail -> assertThat(detail).contains(".inventory.Caller", ".application.result.Result"));
        assertThat(details).allSatisfy(detail -> assertThat(detail).contains(".inventory.Caller"));
        style.split().apply(WITHOUT_WIRING.and(WITHOUT_MODELS)).check(classes);
    }

    private JavaClasses classes(Style style, String scenario) {
        return new ClassFileImporter().withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_JARS)
                .importPackages(FIXTURES + style.fixture() + "." + scenario);
    }

    static Stream<Style> styles() {
        return Stream.of(
                new Style("hexagonal", JMoleculesArchitectureRules.ensureHexagonal(),
                        scope -> JFoundryRules.hexagonal(HexagonalVerificationOptions.defaults().withScope(scope))),
                new Style("onionsimple", JMoleculesArchitectureRules.ensureOnionSimple(),
                        scope -> JFoundryRules.onionSimple(OnionVerificationOptions.defaults().withScope(scope))),
                new Style("onionclassical", JMoleculesArchitectureRules.ensureOnionClassical(),
                        scope -> JFoundryRules.onionClassical(OnionVerificationOptions.defaults().withScope(scope))));
    }

    record Style(String fixture, ArchRule defaults,
            Function<DescribedPredicate<JavaClass>, ArchRule> split) {
        @Override
        public String toString() {
            return fixture;
        }
    }
}
