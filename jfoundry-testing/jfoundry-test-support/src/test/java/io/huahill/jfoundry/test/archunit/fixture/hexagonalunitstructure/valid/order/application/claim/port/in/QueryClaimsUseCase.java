package io.huahill.jfoundry.test.archunit.fixture.hexagonalunitstructure.valid.order.application.claim.port.in;

import io.huahill.jfoundry.test.archunit.fixture.hexagonalunitstructure.valid.order.application.claim.view.ClaimSummary;

import java.util.List;

@org.jmolecules.architecture.hexagonal.PrimaryPort
public interface QueryClaimsUseCase {

    List<ClaimSummary> findAll();
}
