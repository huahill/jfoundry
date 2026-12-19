package io.huahill.jfoundry.domain.selftest;

import io.huahill.jfoundry.domain.statemachine.StateMachine;

final class LeakingPrimitive {
    StateMachine<String, String, String> forbidden;
}
