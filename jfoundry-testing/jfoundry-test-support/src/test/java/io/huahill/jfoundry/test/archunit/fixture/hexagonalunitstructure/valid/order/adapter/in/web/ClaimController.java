package io.huahill.jfoundry.test.archunit.fixture.hexagonalunitstructure.valid.order.adapter.in.web;

import io.huahill.jfoundry.test.archunit.fixture.hexagonalunitstructure.valid.order.application.claim.port.in.ClaimUseCase;
import io.huahill.jfoundry.test.archunit.fixture.hexagonalunitstructure.valid.order.application.claim.port.in.QueryClaimsUseCase;
import io.huahill.jfoundry.test.archunit.fixture.hexagonalunitstructure.valid.order.application.claim.port.in.command.ClaimCommand;
import io.huahill.jfoundry.test.archunit.fixture.hexagonalunitstructure.valid.order.application.claim.view.ClaimSummary;
import io.huahill.jfoundry.test.archunit.fixture.hexagonalunitstructure.valid.order.application.failure.ClaimRejected;

import java.util.List;

@org.jmolecules.architecture.hexagonal.PrimaryAdapter
public class ClaimController {

    private final ClaimUseCase useCase;
    private final QueryClaimsUseCase queries;

    public ClaimController(ClaimUseCase useCase, QueryClaimsUseCase queries) {
        this.useCase = useCase;
        this.queries = queries;
    }

    public void submit(ClaimCommand command) throws ClaimRejected {
        useCase.submit(command);
    }

    public String reasonFor(ClaimRejected rejected) {
        return rejected.getMessage();
    }

    public List<ClaimSummary> summaries() {
        return queries.findAll();
    }
}
