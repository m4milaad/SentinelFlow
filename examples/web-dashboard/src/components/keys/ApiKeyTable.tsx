import { useCallback, useEffect, useState } from "react";
import { BarChart3, Ban, CircleCheck, Download, MoreHorizontal, Pencil, Plus, RefreshCw, Trash2 } from "lucide-react";
import { toast } from "sonner";
import { ConfirmDialog } from "@/components/ConfirmDialog";
import { SearchInput } from "@/components/SearchInput";
import { Section } from "@/components/Section";
import { SplitBar } from "@/components/SplitBar";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Checkbox } from "@/components/ui/checkbox";
import { DropdownMenu, DropdownMenuContent, DropdownMenuItem, DropdownMenuTrigger } from "@/components/ui/dropdown-menu";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table";
import { useApp } from "@/contexts/AppContext";
import { downloadCsv } from "@/lib/csv";
import { expiresIn } from "@/lib/expiry";
import { cn } from "@/lib/utils";
import { rateLimiterApi } from "@/services/rateLimiterApi";
import type { ApiKey, NewApiKey } from "@/types/management";
import { CreateApiKeyDialog, PatternsDialog, SecretDialog, UsageDialog } from "./ApiKeyDialogs";

const day = (iso: string) => new Date(iso).toLocaleDateString(undefined, { dateStyle: "medium" });

const statusOf = (key: ApiKey) =>
  key.expiresAt && Date.parse(key.expiresAt) <= Date.now() ? "Expired" : key.enabled ? "Active" : "Disabled";

const count = (keys: ApiKey[]) => (keys.length === 1 ? keys[0].name : `${keys.length} API keys`);

export const ApiKeyTable = () => {
  const { realtimeMetrics } = useApp();
  const [keys, setKeys] = useState<ApiKey[] | null>(null);
  const [failed, setFailed] = useState(false);
  const [search, setSearch] = useState("");
  const [selected, setSelected] = useState<string[]>([]);
  const [busy, setBusy] = useState(false);
  const [creating, setCreating] = useState(false);
  const [created, setCreated] = useState<NewApiKey | null>(null);
  const [usageOf, setUsageOf] = useState<ApiKey | null>(null);
  const [scoping, setScoping] = useState<ApiKey | null>(null);
  const [regenerating, setRegenerating] = useState<ApiKey | null>(null);
  const [deleting, setDeleting] = useState<ApiKey[] | null>(null);

  const load = useCallback(async () => {
    try {
      const loaded = await rateLimiterApi.getApiKeys();
      setKeys(loaded);
      setSelected((ids) => ids.filter((id) => loaded.some((key) => key.id === id)));
      setFailed(false);
    } catch (error) {
      console.error("Failed to load the API keys:", error);
      setFailed(true);
    }
  }, []);

  useEffect(() => {
    void load();
    const interval = setInterval(load, 10_000);
    return () => clearInterval(interval);
  }, [load]);

  /** Changes every key it can and names the ones it could not. */
  const changeAll = async (targets: ApiKey[], action: (id: string) => Promise<void>, done: string) => {
    setBusy(true);
    const results = await Promise.allSettled(targets.map((key) => action(key.id)));
    const problems = targets.filter((_, i) => results[i].status === "rejected");
    const ok = targets.filter((_, i) => results[i].status === "fulfilled");
    if (ok.length > 0) toast.success(`${count(ok)} ${done}`);
    if (problems.length > 0) toast.error(`Not ${done}: ${problems.map((key) => key.name).join(", ")}`);
    await load();
    setBusy(false);
  };

  const setEnabled = (targets: ApiKey[], enabled: boolean) =>
    changeAll(targets, (id) => rateLimiterApi.setApiKeyEnabled(id, enabled), enabled ? "enabled" : "disabled");

  const regenerate = async (key: ApiKey) => {
    try {
      setCreated(await rateLimiterApi.regenerateApiKey(key.id));
      void load();
    } catch (error) {
      console.error("Failed to regenerate the API key:", error);
      toast.error(`${key.name} was not regenerated`, { description: error instanceof Error ? error.message : undefined });
    }
  };

  const rows = (keys ?? []).filter(({ name }) => name.toLowerCase().includes(search.toLowerCase()));
  const selectable = rows.filter((key) => key.managed);
  const chosen = selectable.filter((key) => selected.includes(key.id));

  return (
    <>
      {failed && <p role="alert">The API keys could not be loaded. Trying again every 10 seconds.</p>}
      {keys && realtimeMetrics && !realtimeMetrics.redisConnected && (
        <p className="rounded-2xl border border-caution/40 px-5 py-3.5 text-sm">
          <strong className="font-medium text-caution">No Redis.</strong> API keys made here are gone when the server
          restarts. Connect Redis to keep them.
        </p>
      )}
      <Section
        title="API keys"
        description="A caller without a valid one gets no answer from the limiter. The numbers cover the last 30 days."
        actions={
          <>
            <SearchInput label="Find an API key" value={search} onChange={setSearch} />
            <Button onClick={() => setCreating(true)}>
              <Plus aria-hidden="true" />
              Create key
            </Button>
          </>
        }
      >
        {chosen.length > 0 && (
          <div className="mb-4 flex flex-wrap items-center gap-2 rounded-xl bg-accent p-2 pl-4" role="group" aria-label="Selected API keys">
            <span className="mr-auto text-sm">{chosen.length} selected</span>
            <Button size="sm" variant="ghost" disabled={busy} onClick={() => setEnabled(chosen, true)}>
              <CircleCheck aria-hidden="true" />
              Enable
            </Button>
            <Button size="sm" variant="ghost" disabled={busy} onClick={() => setEnabled(chosen, false)}>
              <Ban aria-hidden="true" />
              Disable
            </Button>
            <Button
              size="sm"
              variant="ghost"
              onClick={() =>
                downloadCsv("api-keys.csv", [
                  ["name", "key", "status", "created", "expires", "lastUsed", "allowed", "rejected"],
                  ...chosen.map((k) => [
                    k.name, k.hint, statusOf(k), k.createdAt, k.expiresAt, k.lastUsedAt, k.usage.allowed, k.usage.rejected,
                  ]),
                ])
              }
            >
              <Download aria-hidden="true" />
              Export
            </Button>
            <Button size="sm" variant="ghost" disabled={busy} onClick={() => setDeleting(chosen)}>
              <Trash2 aria-hidden="true" />
              Delete
            </Button>
          </div>
        )}

        {!keys ? (
          !failed && <p className="text-sm text-muted-foreground">Loading API keys</p>
        ) : rows.length === 0 ? (
          <p className="text-sm text-muted-foreground">
            {search ? `No API key contains “${search}”.` : "No API keys yet. Create one, so that your apps can call the limiter."}
          </p>
        ) : (
          <Table>
            <TableHeader>
              <TableRow>
                <TableHead className="w-10">
                  <Checkbox
                    aria-label="Select all API keys"
                    disabled={selectable.length === 0}
                    checked={chosen.length === 0 ? false : chosen.length === selectable.length ? true : "indeterminate"}
                    onCheckedChange={(checked) => setSelected(checked === true ? selectable.map((key) => key.id) : [])}
                  />
                </TableHead>
                <TableHead>Name</TableHead>
                <TableHead>Status</TableHead>
                <TableHead className="hidden w-1/5 lg:table-cell">Allowed and rejected</TableHead>
                <TableHead className="hidden md:table-cell">Last used</TableHead>
                <TableHead className="hidden xl:table-cell">Created</TableHead>
                <TableHead>
                  <span className="sr-only">Actions</span>
                </TableHead>
              </TableRow>
            </TableHeader>
            <TableBody>
              {rows.map((key) => {
                const status = statusOf(key);
                return (
                  <TableRow key={key.id} data-state={selected.includes(key.id) ? "selected" : undefined}>
                    <TableCell>
                      {key.managed && (
                        <Checkbox
                          aria-label={`Select ${key.name}`}
                          checked={selected.includes(key.id)}
                          onCheckedChange={(checked) =>
                            setSelected((ids) => (checked ? [...ids, key.id] : ids.filter((id) => id !== key.id)))
                          }
                        />
                      )}
                    </TableCell>
                    <TableCell className="min-w-32">
                      <span className="break-words font-medium">{key.name}</span>
                      <span className="block text-sm text-muted-foreground">
                        {key.managed ? key.hint : "Set on the server, change it there"}
                      </span>
                      {key.patterns?.length > 0 && (
                        <span className="block break-all text-sm text-muted-foreground">Only {key.patterns.join(", ")}</span>
                      )}
                    </TableCell>
                    <TableCell>
                      <Badge variant={status === "Active" ? "secondary" : "outline"}>{status}</Badge>
                      {key.expiresAt && status !== "Expired" && (
                        <span className={cn("mt-1 block text-sm", expiresIn(key) ? "text-caution" : "text-muted-foreground")}>
                          {expiresIn(key) ?? `until ${day(key.expiresAt)}`}
                        </span>
                      )}
                    </TableCell>
                    <TableCell className="hidden lg:table-cell">
                      <SplitBar {...key.usage} />
                      <span className="mt-1 block text-sm text-muted-foreground">
                        {key.usage.allowed.toLocaleString()} / {key.usage.rejected.toLocaleString()}
                      </span>
                    </TableCell>
                    <TableCell className="hidden text-muted-foreground md:table-cell">
                      {key.lastUsedAt
                        ? new Date(key.lastUsedAt).toLocaleString(undefined, { dateStyle: "medium", timeStyle: "short" })
                        : "Never"}
                    </TableCell>
                    <TableCell className="hidden text-muted-foreground xl:table-cell">
                      {key.createdAt && day(key.createdAt)}
                    </TableCell>
                    <TableCell className="py-1 text-right">
                      <DropdownMenu>
                        <DropdownMenuTrigger asChild>
                          <Button variant="ghost" size="icon" aria-label={`Actions for ${key.name}`}>
                            <MoreHorizontal aria-hidden="true" />
                          </Button>
                        </DropdownMenuTrigger>
                        <DropdownMenuContent align="end">
                          <DropdownMenuItem onSelect={() => setUsageOf(key)}>
                            <BarChart3 aria-hidden="true" />
                            Show usage
                          </DropdownMenuItem>
                          {key.managed && (
                            <>
                              <DropdownMenuItem onSelect={() => setEnabled([key], !key.enabled)}>
                                {key.enabled ? <Ban aria-hidden="true" /> : <CircleCheck aria-hidden="true" />}
                                {key.enabled ? "Disable" : "Enable"}
                              </DropdownMenuItem>
                              <DropdownMenuItem onSelect={() => setScoping(key)}>
                                <Pencil aria-hidden="true" />
                                Change its keys
                              </DropdownMenuItem>
                              <DropdownMenuItem onSelect={() => setRegenerating(key)}>
                                <RefreshCw aria-hidden="true" />
                                Regenerate
                              </DropdownMenuItem>
                              <DropdownMenuItem onSelect={() => setDeleting([key])}>
                                <Trash2 aria-hidden="true" />
                                Delete
                              </DropdownMenuItem>
                            </>
                          )}
                        </DropdownMenuContent>
                      </DropdownMenu>
                    </TableCell>
                  </TableRow>
                );
              })}
            </TableBody>
          </Table>
        )}
      </Section>

      {creating && (
        <CreateApiKeyDialog
          onClose={() => setCreating(false)}
          onCreated={(key) => {
            setCreating(false);
            setCreated(key);
            void load();
          }}
        />
      )}
      {created && <SecretDialog apiKey={created} onClose={() => setCreated(null)} />}
      {usageOf && <UsageDialog apiKey={usageOf} onClose={() => setUsageOf(null)} />}
      {scoping && (
        <PatternsDialog
          apiKey={scoping}
          onClose={() => setScoping(null)}
          onSaved={() => {
            setScoping(null);
            void load();
          }}
        />
      )}
      {regenerating && (
        <ConfirmDialog
          title={`Regenerate ${regenerating.name}?`}
          description="The old key stops working within 5 seconds. Its callers are locked out until they use the new one."
          action="Regenerate key"
          onConfirm={() => regenerate(regenerating)}
          onClose={() => setRegenerating(null)}
        />
      )}
      {deleting && (
        <ConfirmDialog
          title={`Delete ${count(deleting)}?`}
          description="Callers that use it are locked out within 5 seconds. This cannot be undone. To lock them out for a while, disable it instead."
          action={deleting.length === 1 ? "Delete key" : "Delete keys"}
          onConfirm={() => changeAll(deleting, (id) => rateLimiterApi.deleteApiKey(id), "deleted")}
          onClose={() => setDeleting(null)}
        />
      )}
    </>
  );
};
