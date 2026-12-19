package io.huahill.jfoundry.test.archunit.fixture.architecturalunits.onionsimple.portmodels.inventory;

@org.jmolecules.architecture.onion.simplified.ApplicationRing
public class Caller {
    private io.huahill.jfoundry.test.archunit.fixture.architecturalunits.onionsimple.portmodels.order.Target target;

    public io.huahill.jfoundry.test.archunit.fixture.architecturalunits.onionsimple.portmodels.order.application.result.Result call(io.huahill.jfoundry.test.archunit.fixture.architecturalunits.onionsimple.portmodels.order.application.command.Command command) {
        return target.invoke(command);
    }
}
