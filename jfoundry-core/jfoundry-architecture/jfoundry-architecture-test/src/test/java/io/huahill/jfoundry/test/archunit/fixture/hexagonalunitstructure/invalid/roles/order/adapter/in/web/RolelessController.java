package io.huahill.jfoundry.test.archunit.fixture.hexagonalunitstructure.invalid.roles.order.adapter.in.web;

import io.huahill.jfoundry.test.archunit.fixture.hexagonalunitstructure.invalid.roles.order.application.claim.port.in.ClaimUseCase;

@org.jmolecules.architecture.hexagonal.PrimaryAdapter
public class RolelessController {

    private final ClaimUseCase useCase;

    public RolelessController(ClaimUseCase useCase) {
        this.useCase = useCase;
    }

    public void submit(String value) {
        useCase.submit(value);
    }
}
