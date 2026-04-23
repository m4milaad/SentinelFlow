package io.sentinelflow.schedule;

/** Accepted and returned for older clients. Limits change at once. */
public record TransitionConfig(int rampUpMinutes, int rampDownMinutes) {}
