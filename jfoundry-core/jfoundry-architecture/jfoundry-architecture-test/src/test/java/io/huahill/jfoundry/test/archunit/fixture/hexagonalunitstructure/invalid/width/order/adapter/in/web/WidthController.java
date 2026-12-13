package io.huahill.jfoundry.test.archunit.fixture.hexagonalunitstructure.invalid.width.order.adapter.in.web;

import io.huahill.jfoundry.test.archunit.fixture.hexagonalunitstructure.invalid.width.order.application.claim.port.in.ClaimUseCase;

@org.jmolecules.architecture.hexagonal.PrimaryAdapter
public class WidthController {

    private final ClaimUseCase useCase;

    public WidthController(ClaimUseCase useCase) {
        this.useCase = useCase;
    }

    public void submit(String value) {
        useCase.submit(value);
    }
}
