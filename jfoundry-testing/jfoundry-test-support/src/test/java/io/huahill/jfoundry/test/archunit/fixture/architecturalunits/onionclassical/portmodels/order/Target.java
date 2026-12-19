package io.huahill.jfoundry.test.archunit.fixture.architecturalunits.onionclassical.portmodels.order;

@org.jmolecules.architecture.onion.classical.ApplicationServiceRing
public interface Target {
    io.huahill.jfoundry.test.archunit.fixture.architecturalunits.onionclassical.portmodels.order.application.result.Result invoke(io.huahill.jfoundry.test.archunit.fixture.architecturalunits.onionclassical.portmodels.order.application.command.Command command);
}
