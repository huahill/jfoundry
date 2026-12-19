package io.huahill.jfoundry.test.archunit.fixture.hexagonalunitstructure.invalid.bypass.order.application.claim.port.in;

@org.jmolecules.architecture.hexagonal.PrimaryPort
public interface ClaimUseCase {

    void submit(String value);
}
