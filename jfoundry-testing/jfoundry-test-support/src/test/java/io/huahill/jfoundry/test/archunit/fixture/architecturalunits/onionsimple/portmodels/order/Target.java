package io.huahill.jfoundry.test.archunit.fixture.architecturalunits.onionsimple.portmodels.order;

@org.jmolecules.architecture.onion.simplified.ApplicationRing
public interface Target {
    io.huahill.jfoundry.test.archunit.fixture.architecturalunits.onionsimple.portmodels.order.application.result.Result invoke(io.huahill.jfoundry.test.archunit.fixture.architecturalunits.onionsimple.portmodels.order.application.command.Command command);
}
