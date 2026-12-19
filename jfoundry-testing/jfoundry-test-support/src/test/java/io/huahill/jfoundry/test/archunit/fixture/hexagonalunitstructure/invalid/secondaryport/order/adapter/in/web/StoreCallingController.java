package io.huahill.jfoundry.test.archunit.fixture.hexagonalunitstructure.invalid.secondaryport.order.adapter.in.web;

import io.huahill.jfoundry.test.archunit.fixture.hexagonalunitstructure.invalid.secondaryport.order.application.claim.port.in.ClaimUseCase;
import io.huahill.jfoundry.test.archunit.fixture.hexagonalunitstructure.invalid.secondaryport.order.application.claim.port.out.ClaimStore;

@org.jmolecules.architecture.hexagonal.PrimaryAdapter
public class StoreCallingController {

    private final ClaimUseCase useCase;
    private final ClaimStore store;

    public StoreCallingController(ClaimUseCase useCase, ClaimStore store) {
        this.useCase = useCase;
        this.store = store;
    }

    public void submit(String value) {
        store.save(value);
        useCase.submit(value);
    }
}
