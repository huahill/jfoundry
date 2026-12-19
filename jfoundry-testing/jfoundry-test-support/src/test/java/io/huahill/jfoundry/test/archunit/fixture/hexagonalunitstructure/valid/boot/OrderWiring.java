package io.huahill.jfoundry.test.archunit.fixture.hexagonalunitstructure.valid.boot;

import io.huahill.jfoundry.test.archunit.fixture.hexagonalunitstructure.valid.order.adapter.out.store.JdbcClaimStore;
import io.huahill.jfoundry.test.archunit.fixture.hexagonalunitstructure.valid.order.application.claim.ClaimService;
import io.huahill.jfoundry.test.archunit.fixture.hexagonalunitstructure.valid.order.application.claim.port.out.ClaimStore;

public class OrderWiring {

    private final ClaimService claimService = new ClaimService(new JdbcClaimStore());
    private final ClaimStore claimStore = new JdbcClaimStore();
}
