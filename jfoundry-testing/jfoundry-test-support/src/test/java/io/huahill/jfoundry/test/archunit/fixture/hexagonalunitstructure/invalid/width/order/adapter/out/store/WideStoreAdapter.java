package io.huahill.jfoundry.test.archunit.fixture.hexagonalunitstructure.invalid.width.order.adapter.out.store;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import io.huahill.jfoundry.test.archunit.fixture.hexagonalunitstructure.invalid.width.order.application.claim.port.out.ClaimStore;

@org.jmolecules.architecture.hexagonal.SecondaryAdapter
public class WideStoreAdapter implements ClaimStore {

    public WideStoreAdapter(Object first, String second, Integer third, Long fourth, List<?> fifth, Map<?, ?> sixth,
            Set<?> seventh, Optional<?> eighth, Object ninth) {}

    @Override
    public void save(String value) {}
}
