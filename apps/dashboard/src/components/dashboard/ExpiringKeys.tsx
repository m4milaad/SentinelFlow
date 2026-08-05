import { useEffect, useState } from "react";
import { expiresIn } from "@/lib/expiry";
import { Link } from "@/lib/router";
import { rateLimiterApi } from "@/services/rateLimiterApi";
import type { ApiKey } from "@/types/management";

/** Shows nothing unless an API key is in its last week. */
export const ExpiringKeys = () => {
  const [keys, setKeys] = useState<ApiKey[]>([]);

  useEffect(() => {
    rateLimiterApi
      .getApiKeys()
      .then(setKeys)
      .catch((error: unknown) => console.error("Failed to load the API keys:", error));
  }, []);

  const expiring = keys.filter(expiresIn);
  if (expiring.length === 0) return null;
  return (
    <p role="status" className="rounded-2xl bg-card px-6 py-4 wrap-anywhere">
      <span className="text-caution">
        {expiring.length === 1
          ? `The API key ${expiring[0].name}: ${expiresIn(expiring[0])?.toLowerCase()}.`
          : `${expiring.length} API keys expire within a week: ${expiring.map((key) => key.name).join(", ")}.`}
      </span>{" "}
      Apps that use {expiring.length === 1 ? "it" : "them"} are refused after that.{" "}
      <Link to="/api-keys" className="underline underline-offset-4">
        Show API keys
      </Link>
    </p>
  );
};
