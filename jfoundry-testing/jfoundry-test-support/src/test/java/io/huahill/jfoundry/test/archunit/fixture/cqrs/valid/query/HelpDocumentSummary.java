package io.huahill.jfoundry.test.archunit.fixture.cqrs.valid.query;

import org.jmolecules.architecture.cqrs.QueryModel;

@QueryModel
record HelpDocumentSummary(String title) {
}
