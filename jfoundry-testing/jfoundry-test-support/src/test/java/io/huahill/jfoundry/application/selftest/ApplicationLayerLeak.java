package io.huahill.jfoundry.application.selftest;

import io.huahill.jfoundry.problem.selftest.UnannotatedProblemMapper;
import io.huahill.jfoundry.quarkus.selftest.BuildTimeFixture;

/// Deliberate violation of {@code application_must_not_depend_on_outer_layers}.
class ApplicationLayerLeak {

    private final UnannotatedProblemMapper problemMapper;

    private final BuildTimeFixture buildTimeFixture;

    ApplicationLayerLeak(UnannotatedProblemMapper problemMapper, BuildTimeFixture buildTimeFixture) {
        this.problemMapper = problemMapper;
        this.buildTimeFixture = buildTimeFixture;
    }
}
