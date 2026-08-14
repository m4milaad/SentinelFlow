import { useCallback, useEffect, useState } from "react";
import { Download } from "lucide-react";
import { SearchInput } from "@/components/SearchInput";
import { Section } from "@/components/Section";
import { Button } from "@/components/ui/button";
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from "@/components/ui/select";
import { downloadCsv } from "@/lib/csv";
import { rateLimiterApi } from "@/services/rateLimiterApi";
import type { AccessLogEntry, ApiKey } from "@/types/management";
import { AccessLogTable } from "./AccessLogTable";
import { outcomes } from "./outcomes";

export const AccessLog = () => {
  const [entries, setEntries] = useState<AccessLogEntry[] | null>(null);
  const [apiKeys, setApiKeys] = useState<ApiKey[]>([]);
  const [failed, setFailed] = useState(false);
  const [search, setSearch] = useState("");
  const [status, setStatus] = useState("all");
  const [apiKeyId, setApiKeyId] = useState("all");

  const load = useCallback(
    () =>
      rateLimiterApi.getAccessLog({
        key: search,
        status: status === "all" ? undefined : status,
        apiKeyId: apiKeyId === "all" ? undefined : apiKeyId,
        limit: "200",
      }),
    [search, status, apiKeyId],
  );

  useEffect(() => {
    rateLimiterApi.getApiKeys().then(setApiKeys).catch((error) => console.error("Failed to load the API keys:", error));
  }, []);

  useEffect(() => {
    let current = true;
    const refresh = async () => {
      try {
        const loaded = await load();
        if (!current) return; // The filter changed meanwhile
        setEntries(loaded);
        setFailed(false);
      } catch (error) {
        console.error("Failed to load the access log:", error);
        if (current) setFailed(true);
      }
    };
    const first = setTimeout(refresh, 200); // Wait until the typing stops
    const interval = setInterval(refresh, 5000);
    return () => {
      current = false;
      clearTimeout(first);
      clearInterval(interval);
    };
  }, [load]);

  const nameOf = (id: string | null) => apiKeys.find((key) => key.id === id)?.name ?? (id ? "Deleted key" : "None");
  const filtered = search || status !== "all" || apiKeyId !== "all";

  return (
    <Section
      title="Latest requests"
      description="The newest 200 that match, updated every 5 seconds. Load tests are left out."
      actions={
        <>
          <SearchInput label="Find a key" value={search} onChange={setSearch} />
          <Select value={status} onValueChange={setStatus}>
            <SelectTrigger className="w-44" aria-label="Outcome">
              <SelectValue />
            </SelectTrigger>
            <SelectContent>
              <SelectItem value="all">All outcomes</SelectItem>
              {Object.entries(outcomes).map(([code, { label }]) => (
                <SelectItem key={code} value={code}>
                  {label}
                </SelectItem>
              ))}
            </SelectContent>
          </Select>
          <Select value={apiKeyId} onValueChange={setApiKeyId}>
            <SelectTrigger className="w-44" aria-label="API key">
              <SelectValue />
            </SelectTrigger>
            <SelectContent>
              <SelectItem value="all">All API keys</SelectItem>
              {apiKeys.map((key) => (
                <SelectItem key={key.id} value={key.id}>
                  {key.name}
                </SelectItem>
              ))}
            </SelectContent>
          </Select>
          <Button
            variant="outline"
            disabled={!entries?.length}
            onClick={() =>
              downloadCsv("access-log.csv", [
                ["time", "key", "apiKey", "address", "status", "tokens", "milliseconds"],
                ...(entries ?? []).map((e) => [e.at, e.key, nameOf(e.apiKeyId), e.address, e.status, e.tokens, e.milliseconds]),
              ])
            }
          >
            <Download aria-hidden="true" />
            Export CSV
          </Button>
        </>
      }
    >
      {failed && (
        <p role="alert" className="mb-4 text-sm">
          The access log could not be loaded. Trying again every 5 seconds.
        </p>
      )}
      {!entries ? (
        !failed && <p className="text-sm text-muted-foreground">Loading requests</p>
      ) : entries.length === 0 ? (
        <p className="text-sm text-muted-foreground">
          {filtered ? "No request matches these filters." : "No requests yet. Each rate limit check shows up here within a second."}
        </p>
      ) : (
        <AccessLogTable entries={entries} nameOf={nameOf} />
      )}
    </Section>
  );
};
