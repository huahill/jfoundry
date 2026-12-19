package io.huahill.jfoundry.test.archunit.fixture.cqrs.invalid.secondary.port.out;

import org.jmolecules.architecture.cqrs.Command;

@Command
record OutboundCommand(String title) {
}
