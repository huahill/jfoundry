package io.huahill.jfoundry.test.archunit.fixture.hexagonalunitstructure.invalid.compositionroot.order.adapter.in.web;

import io.huahill.jfoundry.test.archunit.fixture.hexagonalunitstructure.invalid.compositionroot.order.application.claim.port.in.ClaimUseCase;

@org.jmolecules.architecture.hexagonal.PrimaryAdapter
public class CompositionRootController {

    private final ClaimUseCase useCase;

    public CompositionRootController(ClaimUseCase useCase) {
        this.useCase = useCase;
    }

    public void submit(String value) {
        useCase.submit(value);
    }
}
