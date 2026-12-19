package io.huahill.jfoundry.domain.workflow;

/// A business adapter must verify external evidence before supplying a confirmed decision.
public enum Recovery { RETRY, CONFIRMED_NOT_EXECUTED, CONFIRMED_COMPLETED, STILL_RUNNING }
