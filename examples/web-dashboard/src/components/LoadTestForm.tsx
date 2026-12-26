import { useCallback, useEffect, useState } from "react";
import { Play, Save, Trash2 } from "lucide-react";
import { toast } from "sonner";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from "@/components/ui/select";
import { Textarea } from "@/components/ui/textarea";
import { algorithmName } from "@/lib/format";
import { defaultSettings, headersToText, parseHeaders, patterns } from "@/lib/loadTests";
import { rateLimiterApi } from "@/services/rateLimiterApi";
import type { LoadPattern, LoadTestSettings, LoadTestSetup } from "@/types/management";

const algorithms = ["TOKEN_BUCKET", "SLIDING_WINDOW", "FIXED_WINDOW", "LEAKY_BUCKET"];

const numbers = [
  ["rate", "Requests per second", 1, 10_000],
  ["seconds", "Seconds", 1, 300],
  ["clients", "Clients", 1, 100],
  ["tokens", "Tokens per request", 1, 1_000_000],
  ["timeoutMs", "Timeout in ms", 10, 30_000],
] as const;

const message = (error: unknown) => (error instanceof Error ? error.message : undefined);

export const LoadTestForm = ({ running, onStart }: { running: boolean; onStart: (settings: LoadTestSettings) => void }) => {
  const [settings, setSettings] = useState(defaultSettings);
  const [headers, setHeaders] = useState("");
  const [setups, setSetups] = useState<LoadTestSetup[]>([]);
  const [setupName, setSetupName] = useState("");

  const set = (change: Partial<LoadTestSettings>) => setSettings((prev) => ({ ...prev, ...change }));

  const loadSetups = useCallback(async () => {
    try {
      setSetups(await rateLimiterApi.getLoadTestSetups());
    } catch (error) {
      console.error("Failed to load the saved setups:", error);
      toast.error("The saved setups could not be loaded", { description: message(error) });
    }
  }, []);

  useEffect(() => {
    void loadSetups();
  }, [loadSetups]);

  /** The settings as sent, or null after telling what is wrong. */
  const complete = (): LoadTestSettings | null => {
    try {
      return { ...settings, keyPrefix: settings.keyPrefix.trim(), headers: parseHeaders(headers) };
    } catch (error) {
      toast.error(message(error));
      return null;
    }
  };

  const saveSetup = async (form: HTMLFormElement) => {
    const name = setupName.trim();
    const valid = form.reportValidity() ? complete() : null;
    if (!name || !valid) return;
    try {
      await rateLimiterApi.saveLoadTestSetup({ name, settings: valid });
      toast.success(`${name} saved`);
      void loadSetups();
    } catch (error) {
      console.error("Failed to save the setup:", error);
      toast.error(`${name} was not saved`, { description: message(error) });
    }
  };

  const saved = setups.some(({ name }) => name === setupName.trim());

  const deleteSetup = async () => {
    const name = setupName.trim();
    if (!confirm(`Delete the setup ${name}?`)) return;
    try {
      await rateLimiterApi.deleteLoadTestSetup(name);
      toast.success(`${name} deleted`);
      setSetupName("");
    } catch (error) {
      console.error("Failed to delete the setup:", error);
      toast.error(`${name} was not deleted`, { description: message(error) });
    }
    void loadSetups();
  };

  return (
    <form
      onSubmit={(e) => {
        e.preventDefault();
        const valid = complete();
        if (valid) onStart(valid);
      }}
      className="space-y-5 rounded-2xl bg-card p-5 sm:p-6"
      aria-label="Test settings"
    >
      {setups.length > 0 && (
        <div className="space-y-2">
          <Label htmlFor="setup">Saved setup</Label>
          <Select
            value={saved ? setupName.trim() : ""}
            onValueChange={(name) => {
              const setup = setups.find((s) => s.name === name);
              if (!setup) return;
              setSettings({ ...defaultSettings, ...setup.settings });
              setHeaders(headersToText(setup.settings.headers ?? {}));
              setSetupName(name);
            }}
          >
            <SelectTrigger id="setup">
              <SelectValue placeholder="Choose a setup" />
            </SelectTrigger>
            <SelectContent>
              {setups.map(({ name }) => (
                <SelectItem key={name} value={name}>
                  {name}
                </SelectItem>
              ))}
            </SelectContent>
          </Select>
        </div>
      )}

      <div className="space-y-2">
        <Label htmlFor="target">Key prefix</Label>
        <Input
          id="target"
          value={settings.keyPrefix}
          onChange={(e) => set({ keyPrefix: e.target.value })}
          pattern=".*\S.*"
          maxLength={200}
          required
          autoComplete="off"
          aria-describedby="target-hint"
        />
        <p id="target-hint" className="break-words text-sm text-muted-foreground">
          Each client gets a key and a limit of its own: {settings.keyPrefix.trim() || "prefix"}:0, :1 and so on.
        </p>
      </div>

      <div className="space-y-2">
        <Label htmlFor="pattern">Pattern</Label>
        <Select value={settings.pattern} onValueChange={(value) => set({ pattern: value as LoadPattern })}>
          <SelectTrigger id="pattern" aria-describedby="pattern-hint">
            <SelectValue />
          </SelectTrigger>
          <SelectContent>
            {Object.entries(patterns).map(([value, { name }]) => (
              <SelectItem key={value} value={value}>
                {name}
              </SelectItem>
            ))}
          </SelectContent>
        </Select>
        <p id="pattern-hint" className="text-sm text-muted-foreground">{patterns[settings.pattern].hint}</p>
      </div>

      <div className="grid grid-cols-2 gap-4">
        {numbers.map(([name, label, min, max]) => (
          <div key={name} className="flex flex-col justify-end gap-2">
            <Label htmlFor={name}>{label}</Label>
            <Input
              id={name}
              type="number"
              min={min}
              max={max}
              required
              value={settings[name] || ""}
              onChange={(e) => set({ [name]: e.target.valueAsNumber || 0 })}
            />
          </div>
        ))}
      </div>

      <div className="space-y-2">
        <Label htmlFor="algorithm">Algorithm</Label>
        <Select
          value={settings.algorithm ?? "configured"}
          onValueChange={(value) => set({ algorithm: value === "configured" ? null : value })}
        >
          <SelectTrigger id="algorithm">
            <SelectValue />
          </SelectTrigger>
          <SelectContent>
            <SelectItem value="configured">As configured for the keys</SelectItem>
            {algorithms.map((algorithm) => (
              <SelectItem key={algorithm} value={algorithm}>
                {algorithmName(algorithm)}
              </SelectItem>
            ))}
          </SelectContent>
        </Select>
      </div>

      <div className="space-y-2">
        <Label htmlFor="headers">Headers (optional)</Label>
        <Textarea
          id="headers"
          rows={2}
          value={headers}
          onChange={(e) => setHeaders(e.target.value)}
          placeholder="X-Tenant: demo"
          spellCheck={false}
          aria-describedby="headers-hint"
        />
        <p id="headers-hint" className="text-sm text-muted-foreground">
          One per line, sent with every request. A saved setup keeps them, so leave out secrets.
        </p>
      </div>

      <Button type="submit" className="w-full" disabled={running}>
        <Play aria-hidden="true" />
        {running ? "Test is running" : "Start load test"}
      </Button>

      <div className="space-y-2 border-t pt-5">
        <Label htmlFor="setup-name">Save this setup as</Label>
        <div className="flex gap-2">
          <Input
            id="setup-name"
            value={setupName}
            maxLength={100}
            autoComplete="off"
            placeholder="Checkout peak"
            onChange={(e) => setSetupName(e.target.value)}
          />
          <Button
            type="button"
            variant="outline"
            disabled={!setupName.trim()}
            onClick={(e) => e.currentTarget.form && saveSetup(e.currentTarget.form)}
          >
            <Save aria-hidden="true" />
            Save
          </Button>
          {saved && (
            <Button type="button" variant="ghost" size="icon" aria-label={`Delete the setup ${setupName.trim()}`} onClick={deleteSetup}>
              <Trash2 aria-hidden="true" />
            </Button>
          )}
        </div>
      </div>
    </form>
  );
};
