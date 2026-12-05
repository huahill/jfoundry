package io.huahill.jfoundry.test.archunit.fixture.cqrs.valid.command;

import org.jmolecules.architecture.cqrs.Command;

@Command
record CreateHelpDocumentCommand(String title) {
}
