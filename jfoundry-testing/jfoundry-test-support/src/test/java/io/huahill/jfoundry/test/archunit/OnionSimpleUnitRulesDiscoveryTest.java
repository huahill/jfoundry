package io.huahill.jfoundry.test.archunit;

import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.junit.ArchTests;
import com.tngtech.archunit.lang.ArchRule;
import org.jmolecules.archunit.OnionVerificationOptions;

import static com.tngtech.archunit.core.domain.JavaClass.Predicates.resideOutsideOfPackage;

@AnalyzeClasses(packages = "io.huahill.jfoundry.test.archunit.fixture.architecturalunits.onionsimple.wiring")
class OnionSimpleUnitRulesDiscoveryTest {

    @ArchTest
    static final ArchTests guards = JFoundryRules.onionSimpleGuards();

    @ArchTest
    static final ArchRule style = JFoundryRules.onionSimple(OnionVerificationOptions.defaults()
            .withScope(resideOutsideOfPackage("..boot..")));
}
