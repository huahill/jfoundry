package io.huahill.jfoundry.test.archunit.fixture.hexagonalconventions.valid.port.out;

import org.jmolecules.architecture.hexagonal.SecondaryPort;

@SecondaryPort
public interface HelpDocumentReadModelPort {

    String findTitle();
}
