package com.tomato.live.dispatch.domain;

public enum DispatchJobStatus {
    QUEUED,
    SEARCHING,
    OFFERED,
    ASSIGNED,
    EXHAUSTED,
    CANCELLED
}