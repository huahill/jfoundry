package io.huahill.jfoundry.test.archunit.fixture.hexagonalunitstructure.invalid.secondaryport.order.application.claim.port.out;

@org.jmolecules.architecture.hexagonal.SecondaryPort
public interface ClaimStore {

    void save(String value);
}
