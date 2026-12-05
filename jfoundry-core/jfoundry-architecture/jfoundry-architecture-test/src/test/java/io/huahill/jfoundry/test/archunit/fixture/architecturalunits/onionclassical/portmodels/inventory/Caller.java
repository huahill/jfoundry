package io.huahill.jfoundry.test.archunit.fixture.architecturalunits.onionclassical.portmodels.inventory;

@org.jmolecules.architecture.onion.classical.ApplicationServiceRing
public class Caller {
    private io.huahill.jfoundry.test.archunit.fixture.architecturalunits.onionclassical.portmodels.order.Target target;

    public io.huahill.jfoundry.test.archunit.fixture.architecturalunits.onionclassical.portmodels.order.application.result.Result call(io.huahill.jfoundry.test.archunit.fixture.architecturalunits.onionclassical.portmodels.order.application.command.Command command) {
        return target.invoke(command);
    }
}
