package io.huahill.jfoundry.test.archunit;

import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.junit.ArchTests;
import com.tngtech.archunit.lang.ArchRule;
import org.jmolecules.archunit.HexagonalVerificationOptions;

import static com.tngtech.archunit.core.domain.JavaClass.Predicates.resideOutsideOfPackage;

@AnalyzeClasses(packages = "io.huahill.jfoundry.test.archunit.fixture.architecturalunits.hexagonal.wiring")
class HexagonalUnitRulesDiscoveryTest {

    @ArchTest
    static final ArchTests guards = JFoundryRules.hexagonalGuards();

    @ArchTest
    static final ArchRule style = JFoundryRules.hexagonal(HexagonalVerificationOptions.defaults()
            .withScope(resideOutsideOfPackage("..boot..")));
}
