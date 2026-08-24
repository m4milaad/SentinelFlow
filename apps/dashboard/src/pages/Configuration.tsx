import { useCallback, useEffect, useRef, useState } from "react";
import { Download, LayoutTemplate, Upload } from "lucide-react";
import { toast } from "sonner";
import { PageHeader } from "@/components/layout/PageHeader";
import { DefaultLimitForm, type DefaultLimit } from "@/components/limits/DefaultLimitForm";
import { ImportLimitsDialog } from "@/components/limits/ImportLimitsDialog";
import type { LimitKind } from "@/components/limits/LimitDialog";
import { LimitLookup } from "@/components/limits/LimitLookup";
import { LimitTable } from "@/components/limits/LimitTable";
import { Section } from "@/components/Section";
import { Button } from "@/components/ui/button";
import {
  DropdownMenu,
  DropdownMenuContent,
  DropdownMenuItem,
  DropdownMenuTrigger,
} from "@/components/ui/dropdown-menu";
import { downloadCsv } from "@/lib/csv";
import { downloadJson } from "@/lib/download";
import { csvColumns, limitsToCsv, parseLimitFile, templates, type LimitEntry, type ParsedLimits } from "@/lib/limitFiles";
import type { Limit } from "@/lib/limits";
import { rateLimiterApi, type RateLimiterConfig } from "@/services/rateLimiterApi";

const api = {
  key: {
    save: (name: string, limit: Partial<Limit>) => rateLimiterApi.updateKeyConfig(name, limit as Limit),
    remove: (name: string) => rateLimiterApi.deleteKeyConfig(name),
  },
  pattern: {
    save: (name: string, limit: Partial<Limit>) => rateLimiterApi.updatePatternConfig(name, limit as Limit),
    remove: (name: string) => rateLimiterApi.deletePatternConfig(name),
  },
};

const Configuration = () => {
  const [config, setConfig] = useState<RateLimiterConfig | null>(null);
  const [failed, setFailed] = useState(false);
  const [importing, setImporting] = useState<(ParsedLimits & { source: string }) | null>(null);
  const fileInput = useRef<HTMLInputElement>(null);

  const load = useCallback(async () => {
    try {
      setConfig(await rateLimiterApi.getConfig());
      setFailed(false);
    } catch (error) {
      console.error("Failed to load the limits:", error);
      setFailed(true);
    }
  }, []);

  useEffect(() => {
    void load();
  }, [load]);

  /** Runs a change, then shows what the server has now, also after a partly failed change. */
  const change = async (action: () => Promise<unknown>, done: string, problem: string) => {
    try {
      await action();
      toast.success(done);
      return true;
    } catch (error) {
      console.error(problem, error);
      toast.error(problem, { description: error instanceof Error ? error.message : undefined });
      return false;
    } finally {
      await load();
    }
  };

  const saveDefault = ({ cleanupSeconds, ...limit }: DefaultLimit) =>
    change(
      () => rateLimiterApi.updateDefaultConfig({ ...limit, cleanupIntervalMs: cleanupSeconds * 1000 }),
      "Default limit saved",
      "The default limit was not saved",
    );

  const saveLimit = (kind: LimitKind) => (name: string, limit: Limit, previousName?: string) =>
    change(
      async () => {
        await api[kind].save(name, limit);
        if (previousName && previousName !== name) await api[kind].remove(previousName);
      },
      `Limit for ${name} saved`,
      `The limit for ${name} was not saved`,
    );

  const deleteLimit = (kind: LimitKind) => async (name: string) => {
    await change(
      () => api[kind].remove(name),
      `Limit for ${name} deleted`,
      `The limit for ${name} was not deleted`,
    );
  };

  const importLimits = async (entries: LimitEntry[]) => {
    const problems: string[] = [];
    for (const { kind, name, ...limit } of entries) {
      try {
        await api[kind].save(name, limit);
      } catch (error) {
        console.error(`Failed to save the limit for ${name}:`, error);
        problems.push(name);
      }
    }
    const added = entries.length - problems.length;
    if (added > 0) toast.success(`${added} ${added === 1 ? "limit" : "limits"} added`);
    if (problems.length > 0) toast.error(`Not added: ${problems.join(", ")}`);
    await load();
  };

  return (
    <>
      <PageHeader
        title="Configuration"
        description="Limits for all keys, for groups of keys and for single keys. Changes apply to the next request."
        actions={
          config && (
            <>
              <input
                ref={fileInput}
                type="file"
                accept=".csv,.json,text/csv,application/json"
                className="hidden"
                aria-label="File with limits"
                onChange={async (e) => {
                  const file = e.target.files?.[0];
                  e.target.value = "";
                  if (file) setImporting({ source: file.name, ...parseLimitFile(file.name, await file.text(), config) });
                }}
              />
              <DropdownMenu>
                <DropdownMenuTrigger asChild>
                  <Button variant="outline">
                    <LayoutTemplate aria-hidden="true" />
                    Templates
                  </Button>
                </DropdownMenuTrigger>
                <DropdownMenuContent align="end" className="max-w-80">
                  {templates.map(({ name, description, entries }) => (
                    <DropdownMenuItem
                      key={name}
                      onSelect={() => setImporting({ source: `the ${name} template`, entries, problems: [] })}
                    >
                      <span>
                        <span className="block font-medium">{name}</span>
                        <span className="block text-muted-foreground">{description}</span>
                      </span>
                    </DropdownMenuItem>
                  ))}
                </DropdownMenuContent>
              </DropdownMenu>
              <DropdownMenu>
                <DropdownMenuTrigger asChild>
                  <Button variant="outline">
                    <Upload aria-hidden="true" />
                    Import
                  </Button>
                </DropdownMenuTrigger>
                <DropdownMenuContent align="end">
                  <DropdownMenuItem onSelect={() => fileInput.current?.click()}>CSV or JSON file</DropdownMenuItem>
                  <DropdownMenuItem
                    onSelect={() =>
                      downloadCsv("limits-example.csv", [
                        csvColumns,
                        ["pattern", "user:*", 60, 10, "TOKEN_BUCKET"],
                        ["key", "user:4821", 200, 20, "SLIDING_WINDOW"],
                      ])
                    }
                  >
                    Download a CSV example
                  </DropdownMenuItem>
                </DropdownMenuContent>
              </DropdownMenu>
              <DropdownMenu>
                <DropdownMenuTrigger asChild>
                  <Button variant="outline">
                    <Download aria-hidden="true" />
                    Export
                  </Button>
                </DropdownMenuTrigger>
                <DropdownMenuContent align="end">
                  <DropdownMenuItem onSelect={() => downloadCsv("sentinelflow-limits.csv", limitsToCsv(config))}>
                    CSV
                  </DropdownMenuItem>
                  <DropdownMenuItem onSelect={() => downloadJson("sentinelflow-limits.json", config)}>
                    JSON
                  </DropdownMenuItem>
                </DropdownMenuContent>
              </DropdownMenu>
            </>
          )
        }
      />

      {!config ? (
        failed ? (
          <div className="space-y-4">
            <p>The limits could not be loaded. Check that the server is running.</p>
            <Button onClick={load}>Load again</Button>
          </div>
        ) : (
          <p className="text-muted-foreground">Loading limits</p>
        )
      ) : (
        <>
          {importing && (
            <ImportLimitsDialog
              {...importing}
              config={config}
              onImport={importLimits}
              onClose={() => setImporting(null)}
            />
          )}
          <LimitLookup config={config} />
          <Section title="Default limit" description="For every key without a limit of its own.">
            <DefaultLimitForm config={config} onSave={saveDefault} />
          </Section>
          <LimitTable
            kind="pattern"
            title="Groups of keys"
            description="One pattern sets the same limit for each key it matches. Every key still counts on its own."
            empty="No patterns yet. Add one, for example search:*, to limit many keys the same way."
            limits={config.patternConfigs ?? {}}
            defaults={config}
            onSave={saveLimit("pattern")}
            onDelete={deleteLimit("pattern")}
          />
          <LimitTable
            kind="key"
            title="Single keys"
            description="For keys that need more or less than their group."
            empty="No single keys yet. All keys use a pattern or the default limit."
            limits={config.keyConfigs ?? {}}
            defaults={config}
            onSave={saveLimit("key")}
            onDelete={deleteLimit("key")}
          />
        </>
      )}
    </>
  );
};

export default Configuration;
