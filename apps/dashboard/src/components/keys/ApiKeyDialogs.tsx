import { useEffect, useState } from "react";
import { Check, Copy } from "lucide-react";
import { toast } from "sonner";
import { TrafficChart, TrafficLegend } from "@/components/TrafficChart";
import { Button } from "@/components/ui/button";
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from "@/components/ui/dialog";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { Textarea } from "@/components/ui/textarea";
import { toSamples } from "@/lib/reports";
import { rateLimiterApi } from "@/services/rateLimiterApi";
import type { AccessLogEntry, ApiKey, NewApiKey, TrafficPoint } from "@/types/management";
import { AccessLogTable } from "./AccessLogTable";

const localDay = (date: Date) =>
  `${date.getFullYear()}-${String(date.getMonth() + 1).padStart(2, "0")}-${String(date.getDate()).padStart(2, "0")}`;

const toPatterns = (text: string) => text.split(/[\s,]+/).filter(Boolean);

const PatternsField = ({ value, onChange }: { value: string; onChange: (value: string) => void }) => (
  <div className="space-y-2">
    <Label htmlFor="api-key-patterns">Works for these keys</Label>
    <Textarea
      id="api-key-patterns"
      value={value}
      onChange={(e) => onChange(e.target.value)}
      placeholder="shop:*"
      aria-describedby="api-key-patterns-hint"
    />
    <p id="api-key-patterns-hint" className="text-sm text-muted-foreground">
      One per line, * stands for any text. Leave it empty for every key.
    </p>
  </div>
);

export const PatternsDialog = ({ apiKey, onClose, onSaved }: { apiKey: ApiKey; onClose: () => void; onSaved: () => void }) => {
  const [patterns, setPatterns] = useState(apiKey.patterns.join("\n"));
  const [saving, setSaving] = useState(false);

  const submit = async (e: React.FormEvent) => {
    e.preventDefault();
    setSaving(true);
    try {
      await rateLimiterApi.setApiKeyPatterns(apiKey.id, toPatterns(patterns));
      toast.success(`${apiKey.name} saved`);
      onSaved();
    } catch (error) {
      console.error("Failed to change the API key:", error);
      toast.error(`${apiKey.name} was not saved`, { description: error instanceof Error ? error.message : undefined });
      setSaving(false);
    }
  };

  return (
    <Dialog open onOpenChange={(open) => !open && onClose()}>
      <DialogContent>
        <DialogHeader>
          <DialogTitle className="break-words">What {apiKey.name} may be used for</DialogTitle>
          <DialogDescription>Checks for other keys are refused. A change reaches every server within 5 seconds.</DialogDescription>
        </DialogHeader>
        <form onSubmit={submit} className="space-y-5">
          <PatternsField value={patterns} onChange={setPatterns} />
          <DialogFooter>
            <Button type="button" variant="outline" onClick={onClose}>
              Cancel
            </Button>
            <Button type="submit" disabled={saving}>
              Save
            </Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  );
};

export const CreateApiKeyDialog = ({ onClose, onCreated }: { onClose: () => void; onCreated: (key: NewApiKey) => void }) => {
  const [name, setName] = useState("");
  const [lastDay, setLastDay] = useState("");
  const [patterns, setPatterns] = useState("");
  const [saving, setSaving] = useState(false);

  const submit = async (e: React.FormEvent) => {
    e.preventDefault();
    setSaving(true);
    try {
      // Without a zone the time is local: the key works until the end of that day
      const expiresAt = lastDay ? new Date(`${lastDay}T23:59:59`).toISOString() : null;
      onCreated(await rateLimiterApi.createApiKey(name.trim(), expiresAt, toPatterns(patterns)));
    } catch (error) {
      console.error("Failed to create the API key:", error);
      toast.error("The API key was not created", { description: error instanceof Error ? error.message : undefined });
      setSaving(false);
    }
  };

  return (
    <Dialog open onOpenChange={(open) => !open && onClose()}>
      <DialogContent>
        <DialogHeader>
          <DialogTitle>Create an API key</DialogTitle>
          <DialogDescription>Make one for each app that calls the limiter, so you can tell them apart.</DialogDescription>
        </DialogHeader>
        <form onSubmit={submit} className="space-y-5">
          <div className="space-y-2">
            <Label htmlFor="api-key-name">Name</Label>
            <Input
              id="api-key-name"
              value={name}
              onChange={(e) => setName(e.target.value)}
              placeholder="Shop backend"
              pattern=".*\S.*"
              maxLength={100}
              required
              autoComplete="off"
            />
          </div>
          <div className="space-y-2">
            <Label htmlFor="api-key-expiry">Last day (optional)</Label>
            <Input
              id="api-key-expiry"
              type="date"
              min={localDay(new Date())}
              value={lastDay}
              onChange={(e) => setLastDay(e.target.value)}
            />
          </div>
          <PatternsField value={patterns} onChange={setPatterns} />
          <DialogFooter>
            <Button type="button" variant="outline" onClick={onClose}>
              Cancel
            </Button>
            <Button type="submit" disabled={saving}>
              Create key
            </Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  );
};

export const SecretDialog = ({ apiKey, onClose }: { apiKey: NewApiKey; onClose: () => void }) => {
  const [copied, setCopied] = useState(false);

  const copy = async () => {
    try {
      await navigator.clipboard.writeText(apiKey.secret);
      setCopied(true);
    } catch {
      toast.error("Not copied. Select the key and copy it by hand");
    }
  };

  return (
    <Dialog open onOpenChange={(open) => !open && onClose()}>
      <DialogContent onInteractOutside={(e) => e.preventDefault()}>
        <DialogHeader>
          <DialogTitle className="break-words">Key for {apiKey.name}</DialogTitle>
          <DialogDescription>
            Copy it now. The server only keeps a fingerprint of it, so it cannot be shown again.
          </DialogDescription>
        </DialogHeader>
        <div className="flex gap-2">
          <Input readOnly value={apiKey.secret} aria-label="API key" onFocus={(e) => e.target.select()} />
          <Button variant="outline" onClick={copy}>
            {copied ? <Check aria-hidden="true" /> : <Copy aria-hidden="true" />}
            {copied ? "Copied" : "Copy"}
          </Button>
        </div>
        <p className="text-sm text-muted-foreground">Callers send it as apiKey in each rate limit check.</p>
        <DialogFooter>
          <Button onClick={onClose}>Done</Button>
        </DialogFooter>
      </DialogContent>
    </Dialog>
  );
};

export const UsageDialog = ({ apiKey, onClose }: { apiKey: ApiKey; onClose: () => void }) => {
  const [usage, setUsage] = useState<{ points: TrafficPoint[]; log: AccessLogEntry[] } | null>(null);
  const [failed, setFailed] = useState(false);

  useEffect(() => {
    Promise.all([
      rateLimiterApi.getApiKeyUsage(apiKey.id),
      rateLimiterApi.getAccessLog({ apiKeyId: apiKey.id, limit: "10" }),
    ])
      .then(([points, log]) => setUsage({ points, log }))
      .catch((error) => {
        console.error("Failed to load the usage:", error);
        setFailed(true);
      });
  }, [apiKey.id]);

  return (
    <Dialog open onOpenChange={(open) => !open && onClose()}>
      <DialogContent className="max-h-[90dvh] max-w-3xl overflow-y-auto">
        <DialogHeader>
          <DialogTitle className="break-words">Usage of {apiKey.name}</DialogTitle>
          <DialogDescription>Requests per second over the last 7 days, and the latest requests.</DialogDescription>
        </DialogHeader>
        {failed ? (
          <p role="alert" className="text-sm">The usage could not be loaded. Close this and try again.</p>
        ) : !usage ? (
          <p className="text-sm text-muted-foreground">Loading usage</p>
        ) : (
          <>
            <TrafficLegend />
            <TrafficChart
              samples={toSamples(usage.points)}
              formatAt={(at) => new Date(at).toLocaleString(undefined, { weekday: "short", hour: "numeric" })}
              height={200}
            />
            {usage.log.length > 0 ? (
              <AccessLogTable entries={usage.log} />
            ) : (
              <p className="text-sm text-muted-foreground">None of the latest requests used this key.</p>
            )}
          </>
        )}
      </DialogContent>
    </Dialog>
  );
};
