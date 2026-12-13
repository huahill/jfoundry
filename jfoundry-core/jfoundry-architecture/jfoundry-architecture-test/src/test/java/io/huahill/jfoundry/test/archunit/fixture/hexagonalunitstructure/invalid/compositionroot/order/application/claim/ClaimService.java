package io.huahill.jfoundry.test.archunit.fixture.hexagonalunitstructure.invalid.compositionroot.order.application.claim;

import io.huahill.jfoundry.test.archunit.fixture.hexagonalunitstructure.invalid.compositionroot.boot.Wiring;
import io.huahill.jfoundry.test.archunit.fixture.hexagonalunitstructure.invalid.compositionroot.order.application.claim.port.in.ClaimUseCase;

public class ClaimService implements ClaimUseCase {

    private final String setting = Wiring.setting();

    @Override
    public void submit(String value) {}
}
