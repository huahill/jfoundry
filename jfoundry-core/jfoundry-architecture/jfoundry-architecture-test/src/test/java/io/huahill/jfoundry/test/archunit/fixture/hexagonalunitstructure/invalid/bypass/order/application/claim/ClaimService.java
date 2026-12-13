package io.huahill.jfoundry.test.archunit.fixture.hexagonalunitstructure.invalid.bypass.order.application.claim;

import io.huahill.jfoundry.test.archunit.fixture.hexagonalunitstructure.invalid.bypass.order.application.claim.port.in.ClaimUseCase;

public class ClaimService implements ClaimUseCase {

    @Override
    public void submit(String value) {}
}
