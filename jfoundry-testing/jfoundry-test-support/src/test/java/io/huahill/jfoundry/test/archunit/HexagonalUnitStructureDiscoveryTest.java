package io.huahill.jfoundry.test.archunit;

import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

@AnalyzeClasses(packages = "io.huahill.jfoundry.test.archunit.fixture.hexagonalunitstructure.valid")
class HexagonalUnitStructureDiscoveryTest {

    @ArchTest
    static final ArchRule structure = JFoundryRules.hexagonalUnitStructure(HexagonalUnitStructureOptions.builder()
            .compositionRoot("io.huahill.jfoundry.test.archunit.fixture.hexagonalunitstructure.valid.boot..")
            .build());
}
