package io.huahill.jfoundry.test.archunit.fixture.hexagonalunitstructure.invalid.bypass.order.adapter.in.web;

import io.huahill.jfoundry.test.archunit.fixture.hexagonalunitstructure.invalid.bypass.order.application.claim.ClaimService;
import io.huahill.jfoundry.test.archunit.fixture.hexagonalunitstructure.invalid.bypass.order.application.claim.port.in.ClaimUseCase;

@org.jmolecules.architecture.hexagonal.PrimaryAdapter
public class BypassingController {

    private final ClaimUseCase useCase;
    private final ClaimService service;

    public BypassingController(ClaimUseCase useCase, ClaimService service) {
        this.useCase = useCase;
        this.service = service;
    }

    public void submit(String value) {
        service.submit(value);
    }
}
