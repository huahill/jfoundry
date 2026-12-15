package io.huahill.jfoundry.test.archunit.fixture.hexagonalconventions.valid.port.in;

/// A contract model exposed by the package-level PrimaryPort role; it is part of the port
/// contract and does not have to be an interface.
public record CreateHelpDocumentCommand(String title) {
}
