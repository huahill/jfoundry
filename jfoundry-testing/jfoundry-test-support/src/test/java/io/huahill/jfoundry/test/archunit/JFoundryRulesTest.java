package io.huahill.jfoundry.test.archunit;

import com.tngtech.archunit.junit.ArchTests;
import com.tngtech.archunit.lang.ArchRule;
import org.jmolecules.archunit.HexagonalVerificationOptions;
import org.jmolecules.archunit.OnionVerificationOptions;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/// JFoundryRules must expose explicit primary-style entrypoints, not a catch-all all().
class JFoundryRulesTest {

    @Test
    void exposesRuleGroupsAsNativeArchTests() throws NoSuchMethodException {
        assertThat(JFoundryRules.class.getMethod("hexagonal").getReturnType()).isEqualTo(ArchTests.class);
        assertThat(JFoundryRules.class.getMethod("hexagonalConventions").getReturnType()).isEqualTo(ArchTests.class);
        assertThat(JFoundryRules.class.getMethod("hexagonalStrict").getReturnType()).isEqualTo(ArchTests.class);
        assertThat(JFoundryRules.class.getMethod("onionSimple").getReturnType()).isEqualTo(ArchTests.class);
        assertThat(JFoundryRules.class.getMethod("onionClassical").getReturnType()).isEqualTo(ArchTests.class);
        assertThat(JFoundryRules.class.getMethod("cqrs").getReturnType()).isEqualTo(ArchTests.class);
        assertThat(JFoundryRules.class.getMethod("aggregateRepositoryConventions").getReturnType())
                .isEqualTo(ArchTests.class);
        assertThat(JFoundryRules.class.getMethod("jmoleculesDdd").getReturnType()).isEqualTo(ArchTests.class);
    }

    @Test
    void exposesGuardGroupsAndSeparateUnitBoundaryRules() throws NoSuchMethodException {
        assertThat(JFoundryRules.hexagonalGuards().getDefinitionLocation())
                .isEqualTo(JFoundryRuleSets.HexagonalGuards.class);
        assertThat(JFoundryRules.hexagonalStrictGuards().getDefinitionLocation())
                .isEqualTo(JFoundryRuleSets.HexagonalStrictGuards.class);
        assertThat(JFoundryRules.onionSimpleGuards().getDefinitionLocation())
                .isEqualTo(JFoundryRuleSets.OnionSimpleGuards.class);
        assertThat(JFoundryRules.onionClassicalGuards().getDefinitionLocation())
                .isEqualTo(JFoundryRuleSets.OnionClassicalGuards.class);
        assertThat(JFoundryRules.class.getMethod("hexagonal", HexagonalVerificationOptions.class).getReturnType())
                .isEqualTo(ArchRule.class);
        assertThat(JFoundryRules.class.getMethod("onionSimple", OnionVerificationOptions.class).getReturnType())
                .isEqualTo(ArchRule.class);
        assertThat(JFoundryRules.class.getMethod("onionClassical", OnionVerificationOptions.class).getReturnType())
                .isEqualTo(ArchRule.class);
    }

    @Test
    void rejectsNullUnitBoundaryOptions() {
        assertThatThrownBy(() -> JFoundryRules.hexagonal(null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> JFoundryRules.onionSimple(null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> JFoundryRules.onionClassical(null)).isInstanceOf(NullPointerException.class);
    }

    @Test
    void exposesUnitStructureRulesAsOneParameterizedRule() throws NoSuchMethodException {
        assertThat(JFoundryRules.class
                .getMethod("hexagonalUnitStructure", HexagonalUnitStructureOptions.class).getReturnType())
                .isEqualTo(ArchRule.class);
        assertThatThrownBy(() -> JFoundryRules.hexagonalUnitStructure(null))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void doesNotExposeAllAggregator() {
        assertThatThrownBy(() -> JFoundryRules.class.getDeclaredMethod("all"))
                .isInstanceOf(NoSuchMethodException.class);
    }

    @Test
    void doesNotExposeArchitectureStyleCombinations() {
        assertThatThrownBy(() -> JFoundryRules.class.getMethod("layered"))
                .isInstanceOf(NoSuchMethodException.class);
        assertThatThrownBy(() -> JFoundryRules.class.getMethod("layeredHexagonal"))
                .isInstanceOf(NoSuchMethodException.class);
        assertThatThrownBy(() -> JFoundryRules.class.getMethod("layeredOnionSimple"))
                .isInstanceOf(NoSuchMethodException.class);
        assertThatThrownBy(() -> JFoundryRules.class.getMethod("layeredOnionClassical"))
                .isInstanceOf(NoSuchMethodException.class);
    }

    @Test
    void doesNotExposeMixedJmoleculesNativeAggregator() {
        assertThatThrownBy(() -> JFoundryRules.class.getMethod("jmoleculesNative"))
                .isInstanceOf(NoSuchMethodException.class);
    }

    @Test
    void jmoleculesDddReturnsDddRulesOnly() {
        assertThat(JFoundryRules.jmoleculesDdd().getDefinitionLocation())
                .isEqualTo(JFoundryRuleSets.JmoleculesDdd.class);
    }

    @Test
    void exposesArchitectureStylesExplicitly() {
        assertThat(JFoundryRules.hexagonal().getDefinitionLocation()).isEqualTo(JFoundryRuleSets.Hexagonal.class);
        assertThat(JFoundryRules.onionSimple().getDefinitionLocation()).isEqualTo(JFoundryRuleSets.OnionSimple.class);
        assertThat(JFoundryRules.onionClassical().getDefinitionLocation())
                .isEqualTo(JFoundryRuleSets.OnionClassical.class);
        assertThat(JFoundryRules.noMixedHexagonalAndOnion()).isNotNull();
    }

    @Test
    void explicitArchitectureStylesAreNonNull() {
        assertThat(JFoundryRules.hexagonal()).isNotNull();
        assertThat(JFoundryRules.onionSimple()).isNotNull();
        assertThat(JFoundryRules.onionClassical()).isNotNull();
        assertThat(JFoundryRules.jmoleculesDdd()).isNotNull();
    }
}
