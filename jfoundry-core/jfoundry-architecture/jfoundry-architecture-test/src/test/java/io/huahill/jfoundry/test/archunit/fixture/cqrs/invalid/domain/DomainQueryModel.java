package io.huahill.jfoundry.test.archunit.fixture.cqrs.invalid.domain;

import org.jmolecules.architecture.cqrs.QueryModel;

@QueryModel
record DomainQueryModel(String title) {
}
