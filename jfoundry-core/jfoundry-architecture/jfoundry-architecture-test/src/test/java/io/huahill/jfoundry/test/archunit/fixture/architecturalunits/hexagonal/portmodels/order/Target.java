package io.huahill.jfoundry.test.archunit.fixture.architecturalunits.hexagonal.portmodels.order;

@org.jmolecules.architecture.hexagonal.PrimaryPort
public interface Target {
    io.huahill.jfoundry.test.archunit.fixture.architecturalunits.hexagonal.portmodels.order.application.result.Result invoke(io.huahill.jfoundry.test.archunit.fixture.architecturalunits.hexagonal.portmodels.order.application.command.Command command);
}
