package io.huahill.jfoundry.test.archunit.fixture.hexagonalunitstructure.valid.order.adapter.out.store;

import io.huahill.jfoundry.test.archunit.fixture.hexagonalunitstructure.valid.order.application.claim.port.out.ClaimStore;

@org.jmolecules.architecture.hexagonal.SecondaryAdapter
public class JdbcClaimStore implements ClaimStore {

    @Override
    public void save(String value) {}
}
