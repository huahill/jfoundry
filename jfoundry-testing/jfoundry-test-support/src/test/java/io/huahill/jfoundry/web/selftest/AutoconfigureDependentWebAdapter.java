package io.huahill.jfoundry.web.selftest;

import io.huahill.jfoundry.autoconfigure.selftest.AutoconfigurationFixture;

/// Deliberate violation of {@code infrastructure_must_not_depend_on_spring_autoconfigure}.
class AutoconfigureDependentWebAdapter {

    private final AutoconfigurationFixture fixture;

    AutoconfigureDependentWebAdapter(AutoconfigurationFixture fixture) {
        this.fixture = fixture;
    }
}
