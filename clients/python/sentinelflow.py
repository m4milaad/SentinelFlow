"""Asks a SentinelFlow server whether a request is within its rate limit. Needs only the standard library."""

import asyncio
import http.client
import json
import logging
import threading
import time
from dataclasses import dataclass
from typing import Literal
from urllib.parse import urlsplit

__all__ = ["RateLimitResult", "SentinelFlow"]

_logger = logging.getLogger("sentinelflow")
_WARN_EVERY_SECONDS = 10


@dataclass(frozen=True)
class RateLimitResult:
    allowed: bool
    """Whether to go on with the call"""
    checked: bool = True
    """False when the server gave no answer, so allowed is only the configured fallback"""
    limit: int | None = None
    remaining: int | None = None
    retry_after_seconds: int | None = None
    """When to try again. None if unknown or if the call is allowed"""


class SentinelFlow:
    """Safe to share between threads. Each thread keeps its own connection open."""

    def __init__(self, url: str = "http://localhost:8080", api_key: str | None = None, timeout: float = 0.5,
                 on_failure: Literal["allow", "block"] = "allow"):
        parts = urlsplit(url)
        if parts.scheme not in ("http", "https") or not parts.hostname:
            raise ValueError("url must start with http:// or https://")
        if on_failure not in ("allow", "block"):
            raise ValueError('on_failure must be "allow" or "block"')
        self._connection_type = http.client.HTTPSConnection if parts.scheme == "https" else http.client.HTTPConnection
        self._address = parts.netloc.rpartition("@")[2]
        self._path = parts.path.rstrip("/")
        self._api_key = api_key
        self._timeout = timeout
        self._on_failure = on_failure
        self._local = threading.local()
        self._last_warning = float("-inf")

    def check(self, key: str, tokens: int = 1) -> RateLimitResult:
        """Takes tokens from the limit of key, if there are that many. Never raises for a server problem."""
        if not key or not key.strip() or tokens < 1:
            raise ValueError("Needs a key and at least 1 token")
        try:
            status, headers = self._post("/api/ratelimit/check",
                                         {"key": key, "tokens": tokens, "apiKey": self._api_key})
        except (OSError, http.client.HTTPException) as error:
            return self._not_checked(repr(error))
        if status not in (200, 429):
            return self._not_checked(f"the server refuses the API key, or this address ({status})"
                                     if status in (401, 403) else f"the server answered {status}")

        def number(name: str) -> int | None:
            value = headers.get(name)
            return int(value) if value is not None else None

        return RateLimitResult(status == 200, True, number("X-RateLimit-Limit"), number("X-RateLimit-Remaining"),
                               number("Retry-After") if status == 429 else None)

    async def check_async(self, key: str, tokens: int = 1) -> RateLimitResult:
        """The same in another thread, so that an event loop is not held up."""
        return await asyncio.to_thread(self.check, key, tokens)

    def report_health(self, keys: str, instance: str | None = None, cpu_utilization: float | None = None,
                      error_rate: float | None = None, response_time_p95_ms: float | None = None) -> None:
        """For adaptive limits. Send it about every 15 seconds.

        keys are the rate limit keys whose requests end up at this service, such as "shop:*".
        cpu_utilization and error_rate go from 0 to 1. Raises OSError if the server did not take it.
        """
        status, _ = self._post("/api/ratelimit/adaptive/health", {
            "keys": keys, "instance": instance, "cpuUtilization": cpu_utilization, "errorRate": error_rate,
            "responseTimeP95Ms": response_time_p95_ms})
        if status != 204:
            raise OSError(f"SentinelFlow answered {status}")

    def _post(self, path: str, body: dict) -> tuple[int, http.client.HTTPMessage]:
        headers = {"Content-Type": "application/json"}
        if self._api_key:
            headers["X-Api-Key"] = self._api_key
        content = json.dumps(body).encode()
        connection = getattr(self._local, "connection", None)
        if connection is not None:
            try:
                return self._send(connection, path, content, headers)
            except (ConnectionError, http.client.BadStatusLine):
                pass  # the server closed the idle connection, which says nothing about how it is doing
        connection = self._connection_type(self._address, timeout=self._timeout)
        self._local.connection = connection
        return self._send(connection, path, content, headers)

    def _send(self, connection, path, content, headers):
        try:
            connection.request("POST", self._path + path, content, headers)
            response = connection.getresponse()
            response.read()  # only a read connection is used again
            return response.status, response.headers
        except BaseException:
            connection.close()
            self._local.connection = None
            raise

    def _not_checked(self, why: str) -> RateLimitResult:
        allowed = self._on_failure == "allow"
        now = time.monotonic()
        if now - self._last_warning >= _WARN_EVERY_SECONDS:
            self._last_warning = now
            _logger.warning("Rate limits are not checked, all calls are %s: %s",
                            "allowed" if allowed else "blocked", why)
        return RateLimitResult(allowed, checked=False)
