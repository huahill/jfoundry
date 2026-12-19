package io.huahill.jfoundry.test.archunit.fixture.cqrs.valid.application.composed;

import org.jmolecules.architecture.cqrs.CommandHandler;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;

@CommandHandler
@Retention(RetentionPolicy.RUNTIME)
@interface WriteCommandHandler {
}
