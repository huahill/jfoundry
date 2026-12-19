package io.huahill.jfoundry.test.archunit.fixture.hexagonalunitstructure.invalid.leakycontract.order.adapter.in.web;

import io.huahill.jfoundry.test.archunit.fixture.hexagonalunitstructure.invalid.leakycontract.order.application.claim.port.in.ClaimUseCase;

@org.jmolecules.architecture.hexagonal.PrimaryAdapter
public class LeakyContractController {

    private final ClaimUseCase useCase;

    public LeakyContractController(ClaimUseCase useCase) {
        this.useCase = useCase;
    }
}
