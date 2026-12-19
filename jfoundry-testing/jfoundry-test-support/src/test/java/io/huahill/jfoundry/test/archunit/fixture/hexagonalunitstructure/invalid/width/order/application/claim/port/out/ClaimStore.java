package io.huahill.jfoundry.test.archunit.fixture.hexagonalunitstructure.invalid.width.order.application.claim.port.out;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

@org.jmolecules.architecture.hexagonal.SecondaryPort
public interface ClaimStore {

    void save(String value);

    class StoreConfig {

        public StoreConfig(Object first, String second, Integer third, Long fourth, List<?> fifth, Map<?, ?> sixth,
            Set<?> seventh, Optional<?> eighth, Object ninth) {}
    }
}
