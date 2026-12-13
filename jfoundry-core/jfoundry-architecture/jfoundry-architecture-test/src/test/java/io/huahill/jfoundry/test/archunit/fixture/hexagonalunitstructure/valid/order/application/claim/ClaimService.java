package io.huahill.jfoundry.test.archunit.fixture.hexagonalunitstructure.valid.order.application.claim;

import io.huahill.jfoundry.test.archunit.fixture.hexagonalunitstructure.valid.order.application.claim.port.in.ClaimUseCase;
import io.huahill.jfoundry.test.archunit.fixture.hexagonalunitstructure.valid.order.application.claim.port.in.command.ClaimCommand;
import io.huahill.jfoundry.test.archunit.fixture.hexagonalunitstructure.valid.order.application.claim.port.out.ClaimStore;
import io.huahill.jfoundry.test.archunit.fixture.hexagonalunitstructure.valid.order.application.failure.ClaimRejected;
import io.huahill.jfoundry.test.archunit.fixture.hexagonalunitstructure.valid.order.domain.claim.Claim;

public class ClaimService implements ClaimUseCase {

    private final ClaimStore store;

    public ClaimService(ClaimStore store) {
        this.store = store;
    }

    @Override
    public void submit(String value) {
        store.save(new Claim(value).value());
    }

    public void submit(ClaimCommand command) throws ClaimRejected {
        if (command.value() == null) {
            throw new ClaimRejected("A claim needs a value");
        }
        store.save(new Claim(command.value()).value());
    }
}
