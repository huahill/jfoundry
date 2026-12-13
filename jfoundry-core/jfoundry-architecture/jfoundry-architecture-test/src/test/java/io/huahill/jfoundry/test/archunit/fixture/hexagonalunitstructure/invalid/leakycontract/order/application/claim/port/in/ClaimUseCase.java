package io.huahill.jfoundry.test.archunit.fixture.hexagonalunitstructure.invalid.leakycontract.order.application.claim.port.in;

import io.huahill.jfoundry.test.archunit.fixture.hexagonalunitstructure.invalid.leakycontract.order.application.claim.ClaimService;

@org.jmolecules.architecture.hexagonal.PrimaryPort
public interface ClaimUseCase {

    void submit(ClaimService service, String value);
}
