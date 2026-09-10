import { useCallback, useEffect, useState } from "react";
import { Plus, Send, Trash2 } from "lucide-react";
import { toast } from "sonner";
import { ConfirmDialog } from "@/components/ConfirmDialog";
import { PageHeader } from "@/components/layout/PageHeader";
import { Section } from "@/components/Section";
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
import { rateLimiterApi } from "@/services/rateLimiterApi";
import type { AlertTarget } from "@/types/management";

const message = (error: unknown) => (error instanceof Error ? error.message : undefined);

const AlertDialog = ({ onClose, onSaved }: { onClose: () => void; onSaved: () => void }) => {
  const [name, setName] = useState("");
  const [url, setUrl] = useState("");
  const [rejections, setRejections] = useState("100");
  const [saving, setSaving] = useState(false);

  const submit = async (e: React.FormEvent) => {
    e.preventDefault();
    setSaving(true);
    try {
      await rateLimiterApi.addAlert({ name: name.trim(), url: url.trim(), rejections: Number(rejections) });
      toast.success(`Alerts go to ${name.trim()} now`);
      onSaved();
    } catch (error) {
      console.error("Failed to add the alert:", error);
      toast.error("The alert was not added", { description: message(error) });
      setSaving(false);
    }
  };

  return (
    <Dialog open onOpenChange={(open) => !open && onClose()}>
      <DialogContent>
        <DialogHeader>
          <DialogTitle>Add an alert</DialogTitle>
          <DialogDescription>
            In Slack or Discord, create an incoming webhook for a channel and paste its address here.
          </DialogDescription>
        </DialogHeader>
        <form onSubmit={submit} className="space-y-5">
          <div className="space-y-2">
            <Label htmlFor="alert-name">Name</Label>
            <Input
              id="alert-name"
              value={name}
              onChange={(e) => setName(e.target.value)}
              placeholder="Team channel"
              pattern=".*\S.*"
              maxLength={100}
              required
              autoComplete="off"
            />
          </div>
          <div className="space-y-2">
            <Label htmlFor="alert-url">Webhook address</Label>
            <Input
              id="alert-url"
              type="url"
              value={url}
              onChange={(e) => setUrl(e.target.value)}
              maxLength={2000}
              required
              autoComplete="off"
              aria-describedby="alert-url-help"
            />
            <p id="alert-url-help" className="text-sm text-muted-foreground">
              Anyone who knows it can post there, so it is never shown again.
            </p>
          </div>
          <div className="space-y-2">
            <Label htmlFor="alert-rejections">Rejections within 5 minutes</Label>
            <Input
              id="alert-rejections"
              type="number"
              min={1}
              max={1_000_000}
              value={rejections}
              onChange={(e) => setRejections(e.target.value)}
              required
              aria-describedby="alert-rejections-help"
            />
            <p id="alert-rejections-help" className="text-sm text-muted-foreground">
              You hear about a key when it is rejected this often, at most once an hour.
            </p>
          </div>
          <DialogFooter>
            <Button type="button" variant="outline" onClick={onClose}>
              Cancel
            </Button>
            <Button type="submit" disabled={saving}>
              Add alert
            </Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  );
};

const Alerts = () => {
  const [alerts, setAlerts] = useState<AlertTarget[] | null>(null);
  const [failed, setFailed] = useState(false);
  const [adding, setAdding] = useState(false);
  const [testing, setTesting] = useState<string | null>(null);
  const [deleting, setDeleting] = useState<AlertTarget | null>(null);

  const load = useCallback(async () => {
    try {
      setAlerts(await rateLimiterApi.getAlerts());
      setFailed(false);
    } catch (error) {
      console.error("Failed to load the alerts:", error);
      setFailed(true);
    }
  }, []);

  useEffect(() => {
    void load();
    const interval = setInterval(load, 30_000);
    return () => clearInterval(interval);
  }, [load]);

  const test = async ({ id, name }: AlertTarget) => {
    setTesting(id);
    try {
      await rateLimiterApi.testAlert(id);
      toast.success(`Test sent to ${name}`);
    } catch (error) {
      console.error("Failed to send the test:", error);
      toast.error(`The test did not arrive at ${name}`, { description: message(error) });
    }
    setTesting(null);
  };

  const remove = async ({ id, name }: AlertTarget) => {
    try {
      await rateLimiterApi.deleteAlert(id);
      toast.success(`${name} deleted`);
    } catch (error) {
      console.error("Failed to delete the alert:", error);
      toast.error(`${name} was not deleted`, { description: message(error) });
    }
    void load();
  };

  return (
    <>
      <PageHeader
        title="Alerts"
        description="A message when a key keeps hitting its limit, when an API key is about to expire, and when Redis is lost or back."
      />
      <Section
        title="Where alerts go"
        description="Slack, Discord, or any address that accepts JSON. The server checks every 30 seconds."
        actions={
          <Button variant="outline" onClick={() => setAdding(true)}>
            <Plus aria-hidden="true" />
            Add an alert
          </Button>
        }
      >
        {failed && (
          <p role="alert" className="mb-4 text-sm">
            The alerts could not be loaded. Trying again every 30 seconds.
          </p>
        )}
        {!alerts ? (
          !failed && <p className="text-sm text-muted-foreground">Loading alerts</p>
        ) : alerts.length === 0 ? (
          <p className="text-sm text-muted-foreground">No alerts yet. Add one to hear about problems without watching this page.</p>
        ) : (
          <ul className="divide-y" aria-label="Alerts">
            {alerts.map((alert) => (
              <li key={alert.id} className="flex flex-wrap items-center gap-x-4 gap-y-2 py-3 text-sm">
                <span className="min-w-0 flex-1">
                  <span className="block font-medium wrap-anywhere">{alert.name}</span>
                  <span className="text-muted-foreground wrap-anywhere">
                    {alert.host}, from {alert.rejections.toLocaleString()} rejections in 5 minutes
                  </span>
                </span>
                <Button variant="outline" size="sm" disabled={testing === alert.id} onClick={() => test(alert)}>
                  <Send aria-hidden="true" />
                  Send a test
                </Button>
                <Button variant="ghost" size="icon" aria-label={`Delete ${alert.name}`} onClick={() => setDeleting(alert)}>
                  <Trash2 aria-hidden="true" />
                </Button>
              </li>
            ))}
          </ul>
        )}
      </Section>
      {adding && (
        <AlertDialog
          onClose={() => setAdding(false)}
          onSaved={() => {
            setAdding(false);
            void load();
          }}
        />
      )}
      {deleting && (
        <ConfirmDialog
          title={`Delete ${deleting.name}?`}
          description="No more alerts are sent there. To add it again you need its webhook address."
          action="Delete alert"
          onConfirm={() => remove(deleting)}
          onClose={() => setDeleting(null)}
        />
      )}
    </>
  );
};

export default Alerts;
