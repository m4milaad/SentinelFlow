import { useCallback, useEffect, useState } from "react";
import { Pencil, RotateCcw } from "lucide-react";
import { toast } from "sonner";
import { LimitDialog } from "@/components/limits/LimitDialog";
import { SearchInput } from "@/components/SearchInput";
import { Section } from "@/components/Section";
import { SplitBar } from "@/components/SplitBar";
import { StatCard } from "@/components/StatCard";
import { Button } from "@/components/ui/button";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table";
import { useApp } from "@/contexts/AppContext";
import { algorithmName, formatPercent } from "@/lib/format";
import { resolveLimit, type Limit } from "@/lib/limits";
import { rateLimiterApi, type ActiveKey, type RateLimiterConfig } from "@/services/rateLimiterApi";

/** The keys the limiter counts right now, with their limits. */
export const ActiveKeys = () => {
  const { realtimeMetrics } = useApp();
  const [keys, setKeys] = useState<ActiveKey[] | null>(null);
  const [config, setConfig] = useState<RateLimiterConfig | null>(null);
  const [failed, setFailed] = useState(false);
  const [search, setSearch] = useState("");
  const [editing, setEditing] = useState<string | null>(null);

  const load = useCallback(async () => {
    try {
      const [active, limits] = await Promise.all([rateLimiterApi.getActiveKeys(), rateLimiterApi.getConfig()]);
      setKeys(active.keys);
      setConfig(limits);
      setFailed(false);
    } catch (error) {
      console.error("Failed to load the keys:", error);
      setFailed(true);
    }
  }, []);

  useEffect(() => {
    void load();
    const interval = setInterval(load, 10_000);
    return () => clearInterval(interval);
  }, [load]);

  const saveLimit = async (key: string, limit: Limit) => {
    try {
      await rateLimiterApi.updateKeyConfig(key, limit);
      toast.success(`Limit for ${key} saved`);
      void load();
      return true;
    } catch (error) {
      console.error("Failed to save the limit:", error);
      toast.error(`The limit for ${key} was not saved`);
      return false;
    }
  };

  const reset = async (key: string) => {
    try {
      await rateLimiterApi.resetCounter(key);
      toast.success(`${key} has its full limit again`);
    } catch (error) {
      console.error("Failed to reset the counter:", error);
      toast.error(`The counter of ${key} was not reset`);
    }
    void load();
  };

  const all = (keys ?? [])
    .map((key) => ({
      ...key,
      allowed: realtimeMetrics?.keyMetrics[key.key]?.allowedRequests ?? 0,
      rejected: realtimeMetrics?.keyMetrics[key.key]?.deniedRequests ?? 0,
      wouldBlock: realtimeMetrics?.keyMetrics[key.key]?.wouldBlockRequests ?? 0,
    }))
    .sort((a, b) => b.allowed + b.rejected - (a.allowed + a.rejected));
  const rows = all.filter(({ key }) => key.toLowerCase().includes(search.toLowerCase()));

  const allowed = all.reduce((sum, key) => sum + key.allowed, 0);
  const rejected = all.reduce((sum, key) => sum + key.rejected, 0);

  return (
    <>
      {failed && <p role="alert">The keys could not be loaded. Trying again every 10 seconds.</p>}

      {!keys ? (
        !failed && <p className="text-muted-foreground">Loading keys</p>
      ) : (
        <>
          <div className="grid gap-4 md:grid-cols-3">
            <StatCard label="Active keys" value={all.length.toLocaleString()} />
            <StatCard label="Allowed" value={allowed.toLocaleString()} note="requests of these keys" />
            <StatCard
              label="Rejected"
              value={rejected.toLocaleString()}
              note={`${formatPercent(rejected, allowed + rejected)} of their requests`}
            />
          </div>

          <Section
            title="All active keys"
            description="Users, addresses or services, depending on what your requests send as key."
            actions={<SearchInput label="Find a key" value={search} onChange={setSearch} />}
          >
          {rows.length === 0 ? (
            <p className="text-sm text-muted-foreground">
              {search
                ? `No active key contains “${search}”.`
                : "No active keys. A key shows up here with its first request and leaves when it has been idle."}
            </p>
          ) : (
            <Table>
              <TableHeader>
                <TableRow>
                  <TableHead>Key</TableHead>
                  <TableHead className="text-right">Capacity</TableHead>
                  <TableHead className="hidden md:table-cell">Algorithm</TableHead>
                  <TableHead className="hidden w-1/4 lg:table-cell">Allowed and rejected</TableHead>
                  <TableHead className="text-right">Rejected</TableHead>
                  <TableHead className="hidden text-right sm:table-cell">Last request</TableHead>
                  <TableHead>
                    <span className="sr-only">Actions</span>
                  </TableHead>
                </TableRow>
              </TableHeader>
              <TableBody>
                {rows.map((key) => (
                  <TableRow key={key.key}>
                    <TableCell className="break-all font-medium">{key.key}</TableCell>
                    <TableCell className="text-right">{key.capacity.toLocaleString()}</TableCell>
                    <TableCell className="hidden md:table-cell">{algorithmName(key.algorithm)}</TableCell>
                    <TableCell className="hidden lg:table-cell">
                      <SplitBar allowed={key.allowed} rejected={key.rejected} />
                      <span className="mt-1 block text-sm text-muted-foreground">
                        {key.allowed.toLocaleString()} / {key.rejected.toLocaleString()}
                      </span>
                    </TableCell>
                    <TableCell className="text-right font-medium">
                      {formatPercent(key.rejected, key.allowed + key.rejected)}
                      {key.wouldBlock > 0 && (
                        <span className="block text-sm font-normal text-caution">
                          {formatPercent(key.wouldBlock, key.allowed + key.rejected)} without test mode
                        </span>
                      )}
                    </TableCell>
                    <TableCell className="hidden whitespace-nowrap text-right text-muted-foreground sm:table-cell">
                      {new Date(key.lastAccessTime).toLocaleTimeString()}
                    </TableCell>
                    <TableCell className="whitespace-nowrap py-1 text-right">
                      <Button
                        variant="ghost"
                        size="icon"
                        title="Reset the counter"
                        aria-label={`Reset the counter of ${key.key}`}
                        onClick={() => reset(key.key)}
                      >
                        <RotateCcw aria-hidden="true" />
                      </Button>
                      <Button
                        variant="ghost"
                        size="icon"
                        aria-label={`Set the limit for ${key.key}`}
                        onClick={() => setEditing(key.key)}
                      >
                        <Pencil aria-hidden="true" />
                      </Button>
                    </TableCell>
                  </TableRow>
                ))}
              </TableBody>
            </Table>
          )}
          </Section>
        </>
      )}

      {editing && config && (
        <LimitDialog
          kind="key"
          name={editing}
          lockName
          limit={resolveLimit(editing, config)}
          onClose={() => setEditing(null)}
          onSave={saveLimit}
        />
      )}
    </>
  );
};
