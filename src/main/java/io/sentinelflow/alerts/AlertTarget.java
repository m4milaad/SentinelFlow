package io.sentinelflow.alerts;

/**
 * Where alerts are sent.
 *
 * @param url        a secret: everyone who knows it can post there
 * @param rejections how many rejections of one key within 5 minutes are worth an alert
 */
public record AlertTarget(String id, String name, String url, int rejections) {}
