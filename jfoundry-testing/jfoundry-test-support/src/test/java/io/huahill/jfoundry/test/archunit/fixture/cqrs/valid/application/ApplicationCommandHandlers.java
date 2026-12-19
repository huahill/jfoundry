package io.huahill.jfoundry.test.archunit.fixture.cqrs.valid.application;

import org.jmolecules.architecture.cqrs.CommandDispatcher;
import org.jmolecules.architecture.cqrs.CommandHandler;

class ApplicationCommandHandlers {

    @CommandHandler
    void handle() {
    }

    @CommandDispatcher
    void dispatch() {
    }
}
