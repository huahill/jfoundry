package io.huahill.jfoundry.test.archunit.fixture.hexagonalconventions.invalid.portdirection.secondary.port.out;

import org.jmolecules.architecture.hexagonal.SecondaryPort;
import io.huahill.jfoundry.test.archunit.fixture.hexagonalconventions.invalid.portdirection.secondary.port.in.InboundRequest;

@SecondaryPort
public interface LeakySecondaryPort {

    void store(InboundRequest request);
}
