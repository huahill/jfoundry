package io.huahill.jfoundry.test.archunit.fixture.hexagonalunitstructure.invalid.unpublished.order.adapter.in.web;

import io.huahill.jfoundry.test.archunit.fixture.hexagonalunitstructure.invalid.unpublished.order.application.claim.port.in.ClaimUseCase;
import io.huahill.jfoundry.test.archunit.fixture.hexagonalunitstructure.invalid.unpublished.order.application.claim.view.UnpublishedView;

import java.util.List;

@org.jmolecules.architecture.hexagonal.PrimaryAdapter
public class UnpublishedViewController {

    private final ClaimUseCase useCase;

    public UnpublishedViewController(ClaimUseCase useCase) {
        this.useCase = useCase;
    }

    public void submit(String value) {
        useCase.submit(value);
    }

    public List<UnpublishedView> summaries() {
        return List.of();
    }
}
