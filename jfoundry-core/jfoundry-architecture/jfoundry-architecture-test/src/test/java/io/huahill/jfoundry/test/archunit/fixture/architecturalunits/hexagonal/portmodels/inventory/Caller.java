package io.huahill.jfoundry.test.archunit.fixture.architecturalunits.hexagonal.portmodels.inventory;

@org.jmolecules.architecture.hexagonal.Application
public class Caller {
    private io.huahill.jfoundry.test.archunit.fixture.architecturalunits.hexagonal.portmodels.order.Target target;

    public io.huahill.jfoundry.test.archunit.fixture.architecturalunits.hexagonal.portmodels.order.application.result.Result call(io.huahill.jfoundry.test.archunit.fixture.architecturalunits.hexagonal.portmodels.order.application.command.Command command) {
        return target.invoke(command);
    }
}
