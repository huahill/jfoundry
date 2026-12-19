package io.huahill.jfoundry.domain.selftest;

import io.huahill.jfoundry.http.selftest.UnannotatedHttpAdapter;
import io.huahill.jfoundry.quarkus.selftest.BuildTimeFixture;

/// Deliberate violation of {@code domain_must_not_depend_on_outer_layers}.
class DomainLayerLeak {

    private final UnannotatedHttpAdapter adapter;

    private final BuildTimeFixture buildTimeFixture;

    DomainLayerLeak(UnannotatedHttpAdapter adapter, BuildTimeFixture buildTimeFixture) {
        this.adapter = adapter;
        this.buildTimeFixture = buildTimeFixture;
    }
}
