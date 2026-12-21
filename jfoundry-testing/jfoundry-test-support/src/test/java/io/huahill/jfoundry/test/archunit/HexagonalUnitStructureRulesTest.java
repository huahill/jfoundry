package io.huahill.jfoundry.test.archunit;

import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.lang.ArchRule;
import io.huahill.jfoundry.test.archunit.fixture.hexagonalunitstructure.invalid.vocabulary.order.domain.Amount;
import io.huahill.jfoundry.test.archunit.fixture.hexagonalunitstructure.invalid.vocabulary.order.domain.Category;
import io.huahill.jfoundry.test.archunit.fixture.hexagonalunitstructure.invalid.vocabulary.order.domain.ClaimId;
import io.huahill.jfoundry.test.archunit.fixture.hexagonalunitstructure.invalid.vocabulary.order.domain.view.DomainView;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/// Every part of the unit structure rules rejects a counterexample and refuses to pass when it
/// finds nothing to check.
class HexagonalUnitStructureRulesTest {

    private static final String FIXTURES = "io.huahill.jfoundry.test.archunit.fixture.hexagonalunitstructure.";
    private static final ClassFileImporter IMPORTER = new ClassFileImporter();

    @Test
    void evenAnExplicitlySharedIdentifierCannotCrossUnits() {
        var options = HexagonalUnitStructureOptions.builder().allowInboundDomainValues(ClaimId.class).build();
        var scope = IMPORTER.importPackages(FIXTURES + "invalid.vocabulary", FIXTURES + "invalid.otherunit");
        var result = HexagonalUnitStructureRules.inboundContractStaysOutOfApplicationInternals(options).evaluate(scope);
        assertThat(result.getFailureReport().getDetails())
                .anySatisfy(line -> assertThat(line).contains("Lookup>", "order.domain.ClaimId> via"));
    }

    @Test
    void acceptsAUnitThatIsEnteredOnlyThroughItsInboundContract() {
        all(withCompositionRoot("valid.boot..")).check(classes("valid"));
    }

    @Test
    void rejectsADrivingAdapterThatDependsOnTheServiceBehindThePort() {
        assertThat(violations(all(), "invalid.bypass")).singleElement().satisfies(line -> assertThat(line)
                .contains("Driving adapter <" + FIXTURES + "invalid.bypass.order.adapter.in.web.BypassingController"
                                + "> depends on types of unit <" + FIXTURES + "invalid.bypass.order>",
                        "<" + FIXTURES + "invalid.bypass.order.application.claim.ClaimService> via",
                        "(BypassingController.java:"));
    }

    @Test
    void rejectsADrivingAdapterThatDependsOnAnOutboundPort() {
        assertThat(violations(all(), "invalid.secondaryport")).singleElement().satisfies(line -> assertThat(line)
                .contains("StoreCallingController> depends on types of unit",
                        "<" + FIXTURES + "invalid.secondaryport.order.application.claim.port.out.ClaimStore> via",
                        "(StoreCallingController.java:"));
    }

    @Test
    void rejectsAnInboundContractThatExposesTheServiceBehindIt() {
        assertThat(violations(all(), "invalid.leakycontract")).singleElement().satisfies(line -> assertThat(line)
                .contains("Inbound contract class <" + FIXTURES
                                + "invalid.leakycontract.order.application.claim.port.in.ClaimUseCase"
                                + "> depends on types outside the inbound contract:",
                        "<" + FIXTURES + "invalid.leakycontract.order.application.claim.ClaimService> via"));
    }

    @Test
    void rejectsDomainAndOutboundTypesAtTheContractEvenWithoutADriver() {
        var rule = HexagonalUnitStructureRules.inboundContractStaysOutOfApplicationInternals();
        var contracts = classes("invalid.vocabulary").that(JavaClass.Predicates.resideOutsideOfPackage("..adapter.."));
        assertThat(rule.evaluate(contracts).getFailureReport().getDetails()).satisfiesExactlyInAnyOrder(
                line -> assertThat(line).contains("ClaimUseCase>", "domain.ClaimId> via"),
                line -> assertThat(line).contains("ClaimUseCase$Command>", "domain.Category> via", "domain.Amount> via"),
                line -> assertThat(line).contains("ClaimView>", "domain.ClaimId> via",
                        "port.out.StoredClaim> via", "domain.view.DomainView> via"));
    }

    @Test
    void acceptsAContractUsingAllThreeKindsOfSelectedValues() {
        var options = HexagonalUnitStructureOptions.builder()
                .allowInboundDomainValues(ClaimId.class, Amount.class, Category.class).build();
        var scope = classes("invalid.vocabulary").that(JavaClass.Predicates.resideOutsideOfPackage("..application.view"));
        HexagonalUnitStructureRules.inboundContractStaysOutOfApplicationInternals(options).check(scope);
    }

    @Test
    void sharesOnlyNamedValuesAndNeverExtendsTheDrivingAdapterVocabulary() {
        var options = HexagonalUnitStructureOptions.builder()
                .allowInboundDomainValues(ClaimId.class, Amount.class, Category.class).build();
        var contract = HexagonalUnitStructureRules.inboundContractStaysOutOfApplicationInternals(options);
        assertThat(violations(contract, "invalid.vocabulary")).singleElement().satisfies(line -> assertThat(line)
                .contains("ClaimView>", "port.out.StoredClaim> via", "domain.view.DomainView> via")
                .doesNotContain("domain.ClaimId>"));
        assertThat(violations(all(options), "invalid.vocabulary"))
                .anySatisfy(line -> assertThat(line).contains("Driving adapter", "ClaimDriver>", "domain.ClaimId> via"))
                .noneMatch(line -> line.contains("ClaimUseCase$Command>"));
    }

    @Test
    void leavesUnlistedValuesPrivateAndRejectsOrdinaryDomainRecords() {
        var options = HexagonalUnitStructureOptions.builder().allowInboundDomainValues(Amount.class).build();
        assertThat(violations(HexagonalUnitStructureRules.inboundContractStaysOutOfApplicationInternals(options),
                "invalid.vocabulary"))
                .anySatisfy(line -> assertThat(line).contains("ClaimUseCase$Command>", "domain.Category> via")
                        .doesNotContain("domain.Amount>"));
        assertThatThrownBy(() -> HexagonalUnitStructureOptions.builder().allowInboundDomainValues(DomainView.class))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void requiresEveryApplicationCorePackageToDeclareItsRole() {
        assertThat(violations(all(), "invalid.roles")).singleElement().satisfies(line -> assertThat(line)
                .contains("Package <" + FIXTURES + "invalid.roles.order.application.claim>",
                        "unit <" + FIXTURES + "invalid.roles.order>", "does not declare @Application",
                        "and has no package-info"));
    }

    @Test
    void rejectsAUnitThatReachesItsCompositionRootOnlyWhenOneIsDeclared() {
        all().check(classes("invalid.compositionroot"));

        assertThat(violations(all(withCompositionRoot("invalid.compositionroot.boot..")), "invalid.compositionroot"))
                .singleElement()
                .satisfies(line -> assertThat(line)
                        .contains("Class <" + FIXTURES + "invalid.compositionroot.order.application.claim.ClaimService"
                                        + "> of unit <" + FIXTURES + "invalid.compositionroot.order"
                                        + "> depends on the composition root:",
                                "<" + FIXTURES + "invalid.compositionroot.boot.Wiring> via",
                                "(ClaimService.java:"));
    }

    @Test
    void limitsOnlyTheConstructorWidthOfApplicationServices() {
        assertThat(violations(all(), "invalid.width")).singleElement().satisfies(line -> assertThat(line)
                .contains("Application service <" + FIXTURES + "invalid.width.order.application.claim.WideService>",
                        "constructor with 8 parameters", "(WideService.java:"));

        all(HexagonalUnitStructureOptions.builder().maxConstructorParameters(8).build())
                .check(classes("invalid.width"));
    }

    @Test
    void refusesToPassWhenNoUnitIsAnalyzed() {
        List<String> details = violations(all(withCompositionRoot("invalid.compositionroot.boot..")),
                "invalid.compositionroot.boot");

        assertThat(details).hasSize(5).allSatisfy(line -> assertThat(line).contains("No @Hexagon unit was found"));
    }

    @Test
    void refusesToPassWhenAUnitHasNoWayIn() {
        assertThat(violations(all(), "hollow")).satisfiesExactlyInAnyOrder(
                line -> assertThat(line).contains("No driving adapter was found"),
                line -> assertThat(line).contains("No inbound contract was found"),
                line -> assertThat(line).contains("No inbound contract class was found"));
    }

    @Test
    void refusesToPassWhenAUnitHasNoApplicationCore() {
        assertThat(violations(all(), "empty")).satisfiesExactlyInAnyOrder(
                line -> assertThat(line).contains("No driving adapter was found"),
                line -> assertThat(line).contains("No inbound contract was found"),
                line -> assertThat(line).contains("No inbound contract class was found"),
                line -> assertThat(line).contains("No application core package with classes was found"),
                line -> assertThat(line).contains("No application service was found"));
    }

    @Test
    void reportsAViolationInsideANestedUnitOnce() {
        assertThat(violations(all(), "nested")).singleElement().satisfies(line -> assertThat(line)
                .contains("Package <" + FIXTURES + "nested.outer.inner.application.inner>",
                        "unit <" + FIXTURES + "nested.outer.inner>"));
    }

    @Test
    void admitsTheFailureVocabularyOfAUnitThatIsOnlyPartlyAnalyzed() throws ClassNotFoundException {
        JavaClasses part = IMPORTER.importClasses(
                Class.forName(FIXTURES + "valid.order.package-info"),
                Class.forName(FIXTURES + "valid.order.adapter.in.web.ClaimController"),
                Class.forName(FIXTURES + "valid.order.application.claim.port.in.ClaimUseCase"),
                Class.forName(FIXTURES + "valid.order.application.claim.port.in.QueryClaimsUseCase"),
                Class.forName(FIXTURES + "valid.order.application.claim.port.in.command.ClaimCommand"),
                Class.forName(FIXTURES + "valid.order.application.claim.view.ClaimSummary"));

        HexagonalUnitStructureRules.drivingAdaptersUseOnlyTheInboundContract().check(part);
    }

    @Test
    void rejectsAReadModelThatNoInboundPortExposes() {
        assertThat(violations(all(), "invalid.unpublished")).singleElement().satisfies(line -> assertThat(line)
                .contains("UnpublishedViewController",
                        "<" + FIXTURES + "invalid.unpublished.order.application.claim.view.UnpublishedView> via"));
    }

    @Test
    void optionsStartWithTheRecommendedWidthAndNoCompositionRoot() {
        HexagonalUnitStructureOptions options = HexagonalUnitStructureOptions.builder().build();

        assertThat(options.maxConstructorParameters())
                .isEqualTo(HexagonalUnitStructureOptions.DEFAULT_MAX_CONSTRUCTOR_PARAMETERS);
        assertThat(options.compositionRootPackages()).isEmpty();
    }

    @Test
    void optionsRejectWhatTheyCannotCheck() {
        assertThatThrownBy(() -> HexagonalUnitStructureOptions.builder().compositionRoot(" "))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> HexagonalUnitStructureOptions.builder().compositionRoot((String[]) null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> HexagonalUnitStructureOptions.builder().maxConstructorParameters(-1))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> JFoundryRules.hexagonalUnitStructure(null))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void singleRulesRejectOptionsTheyCannotWorkWith() {
        assertThatThrownBy(() -> HexagonalUnitStructureRules.unitsMustNotDependOnTheCompositionRoot(null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> HexagonalUnitStructureRules.applicationServicesStayNarrow(null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> HexagonalUnitStructureRules.unitsMustNotDependOnTheCompositionRoot(
                HexagonalUnitStructureOptions.builder().build()))
                .isInstanceOf(IllegalStateException.class);
    }

    private static ArchRule all() {
        return JFoundryRules.hexagonalUnitStructure(HexagonalUnitStructureOptions.builder().build());
    }

    private static ArchRule all(HexagonalUnitStructureOptions options) {
        return JFoundryRules.hexagonalUnitStructure(options);
    }

    private static HexagonalUnitStructureOptions withCompositionRoot(String packageIdentifier) {
        return HexagonalUnitStructureOptions.builder().compositionRoot(FIXTURES + packageIdentifier).build();
    }

    private static JavaClasses classes(String fixture) {
        return IMPORTER.importPackages(FIXTURES + fixture);
    }

    private static List<String> violations(ArchRule rule, String fixture) {
        return rule.evaluate(classes(fixture)).getFailureReport().getDetails();
    }
}
