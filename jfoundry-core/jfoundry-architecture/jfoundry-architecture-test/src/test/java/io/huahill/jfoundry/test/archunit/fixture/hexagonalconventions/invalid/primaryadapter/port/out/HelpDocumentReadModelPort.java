package io.huahill.jfoundry.test.archunit.fixture.hexagonalconventions.invalid.primaryadapter.port.out;

import org.jmolecules.architecture.hexagonal.SecondaryPort;

@SecondaryPort
public interface HelpDocumentReadModelPort {

    String findTitle();
}
