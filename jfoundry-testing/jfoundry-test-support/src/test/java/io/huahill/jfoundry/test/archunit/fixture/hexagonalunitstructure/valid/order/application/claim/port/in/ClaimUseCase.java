package io.huahill.jfoundry.test.archunit.fixture.hexagonalunitstructure.valid.order.application.claim.port.in;

import io.huahill.jfoundry.test.archunit.fixture.hexagonalunitstructure.valid.order.application.claim.port.in.command.ClaimCommand;
import io.huahill.jfoundry.test.archunit.fixture.hexagonalunitstructure.valid.order.application.failure.ClaimRejected;

@org.jmolecules.architecture.hexagonal.PrimaryPort
public interface ClaimUseCase {

    void submit(String value);

    void submit(ClaimCommand command) throws ClaimRejected;
}
