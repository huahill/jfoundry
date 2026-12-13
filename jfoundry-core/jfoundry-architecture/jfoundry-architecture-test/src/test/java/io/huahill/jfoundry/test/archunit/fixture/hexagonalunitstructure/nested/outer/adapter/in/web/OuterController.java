package io.huahill.jfoundry.test.archunit.fixture.hexagonalunitstructure.nested.outer.adapter.in.web;

import io.huahill.jfoundry.test.archunit.fixture.hexagonalunitstructure.nested.outer.application.outer.port.in.OuterUseCase;

@org.jmolecules.architecture.hexagonal.PrimaryAdapter
public class OuterController {

    private final OuterUseCase useCase;

    public OuterController(OuterUseCase useCase) {
        this.useCase = useCase;
    }

    public void run(String value) {
        useCase.run(value);
    }
}
