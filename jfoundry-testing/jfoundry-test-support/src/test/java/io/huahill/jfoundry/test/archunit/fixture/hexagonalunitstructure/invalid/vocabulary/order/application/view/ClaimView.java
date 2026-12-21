package io.huahill.jfoundry.test.archunit.fixture.hexagonalunitstructure.invalid.vocabulary.order.application.view;

import io.huahill.jfoundry.test.archunit.fixture.hexagonalunitstructure.invalid.vocabulary.order.application.port.out.StoredClaim;
import io.huahill.jfoundry.test.archunit.fixture.hexagonalunitstructure.invalid.vocabulary.order.domain.ClaimId;
import io.huahill.jfoundry.test.archunit.fixture.hexagonalunitstructure.invalid.vocabulary.order.domain.view.DomainView;

public record ClaimView(ClaimId id, StoredClaim stored, DomainView domain) {}
