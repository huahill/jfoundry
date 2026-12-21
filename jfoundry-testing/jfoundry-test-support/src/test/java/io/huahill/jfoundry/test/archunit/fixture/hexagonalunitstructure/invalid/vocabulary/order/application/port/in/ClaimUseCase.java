package io.huahill.jfoundry.test.archunit.fixture.hexagonalunitstructure.invalid.vocabulary.order.application.port.in;

import io.huahill.jfoundry.test.archunit.fixture.hexagonalunitstructure.invalid.vocabulary.order.application.view.ClaimView;
import io.huahill.jfoundry.test.archunit.fixture.hexagonalunitstructure.invalid.vocabulary.order.domain.Amount;
import io.huahill.jfoundry.test.archunit.fixture.hexagonalunitstructure.invalid.vocabulary.order.domain.Category;
import io.huahill.jfoundry.test.archunit.fixture.hexagonalunitstructure.invalid.vocabulary.order.domain.ClaimId;

public interface ClaimUseCase {

    ClaimId create(Command command);

    ClaimView find(String id);

    record Command(Category category, Amount amount) {}
}
