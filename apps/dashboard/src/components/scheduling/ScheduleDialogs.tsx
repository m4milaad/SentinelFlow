import { useState, type ReactNode } from "react";
import { toast } from "sonner";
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
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from "@/components/ui/select";
import { ToggleGroup, ToggleGroupItem } from "@/components/ui/toggle-group";
import { DAYS, fromCron, toCron } from "@/lib/schedules";
import { rateLimiterApi } from "@/services/rateLimiterApi";
import type { ScheduleRequest, ScheduleResponse } from "@/types/scheduling";

interface DialogProps {
  onClose: () => void;
  onSaved: () => void;
}

const FormDialog = ({ title, description, action, failure, save, onClose, onSaved, children }: DialogProps & {
  title: string;
  description: string;
  action: string;
  failure: string;
  /** Returns what to tell the user afterwards */
  save: () => Promise<string>;
  children: ReactNode;
}) => {
  const [saving, setSaving] = useState(false);

  const submit = async (e: React.FormEvent) => {
    e.preventDefault();
    setSaving(true);
    try {
      toast.success(await save());
      onSaved();
    } catch (error) {
      console.error(`${failure}:`, error);
      toast.error(failure, { description: error instanceof Error ? error.message : undefined });
      setSaving(false);
    }
  };

  return (
    <Dialog open onOpenChange={(open) => !open && onClose()}>
      <DialogContent className="max-h-[90vh] overflow-y-auto">
        <DialogHeader>
          <DialogTitle className="break-words">{title}</DialogTitle>
          <DialogDescription>{description}</DialogDescription>
        </DialogHeader>
        <form onSubmit={submit} className="space-y-5">
          {children}
          <DialogFooter>
            <Button type="button" variant="outline" onClick={onClose}>
              Cancel
            </Button>
            <Button type="submit" disabled={saving}>
              {action}
            </Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  );
};

const Field = ({ id, label, value, onChange, ...input }: Omit<React.ComponentProps<typeof Input>, "onChange"> & {
  id: string;
  label: string;
  onChange: (value: string) => void;
}) => (
  <div className="space-y-2">
    <Label htmlFor={id}>{label}</Label>
    <Input id={id} value={value} onChange={(e) => onChange(e.target.value)} required autoComplete="off" {...input} />
  </div>
);

const Pair = ({ children }: { children: ReactNode }) => <div className="grid gap-4 sm:grid-cols-2">{children}</div>;

const Choice = ({ id, label, value, onChange, options }: {
  id: string;
  label: string;
  value: string;
  onChange: (value: string) => void;
  options: Record<string, string>;
}) => (
  <div className="space-y-2">
    <Label htmlFor={id}>{label}</Label>
    <Select value={value} onValueChange={onChange}>
      <SelectTrigger id={id}>
        <SelectValue />
      </SelectTrigger>
      <SelectContent>
        {Object.entries(options).map(([key, text]) => (
          <SelectItem key={key} value={key}>
            {text}
          </SelectItem>
        ))}
      </SelectContent>
    </Select>
  </div>
);

/** Value for a datetime-local input, which has no time zone and means local time */
const toLocalInput = (iso?: string | null) => {
  if (!iso) return "";
  const date = new Date(iso);
  return new Date(date.getTime() - date.getTimezoneOffset() * 60_000).toISOString().slice(0, 16);
};

const startMode = (schedule: ScheduleResponse | null) => {
  if (!schedule) return "weekly";
  if (schedule.type !== "RECURRING") return "once";
  return fromCron(schedule.cronExpression, schedule.durationMinutes) ? "weekly" : "cron";
};

export const ScheduleDialog = ({ schedule, ...dialog }: DialogProps & { schedule: ScheduleResponse | null }) => {
  const [mode, setMode] = useState(() => startMode(schedule));
  const [form, setForm] = useState(() => ({
    name: schedule?.name ?? "",
    keyPattern: schedule?.keyPattern ?? "",
    timezone: schedule?.timezone ?? Intl.DateTimeFormat().resolvedOptions().timeZone,
    cron: schedule?.cronExpression ?? "",
    duration: String(schedule?.durationMinutes ?? 60),
    start: toLocalInput(schedule?.startTime),
    end: toLocalInput(schedule?.endTime),
    capacity: String(schedule?.limits.capacity ?? 100),
    refillRate: String(schedule?.limits.refillRate ?? 10),
    priority: String(schedule?.priority ?? 0),
    ...(fromCron(schedule?.cronExpression, schedule?.durationMinutes) ?? {
      days: DAYS.slice(0, 5),
      from: "09:00",
      to: "17:00",
    }),
  }));
  const set = (field: keyof typeof form) => (value: string | string[]) =>
    setForm((current) => ({ ...current, [field]: value }));

  const times = (): Partial<ScheduleRequest> => {
    if (mode === "once") {
      return {
        type: schedule?.type === "EVENT_DRIVEN" ? "EVENT_DRIVEN" : "ONE_TIME",
        startTime: new Date(form.start).toISOString(),
        endTime: new Date(form.end).toISOString(),
      };
    }
    return {
      type: "RECURRING",
      ...(mode === "weekly" ? toCron(form) : { cronExpression: form.cron, durationMinutes: Number(form.duration) }),
    };
  };

  const save = async () => {
    if (mode === "weekly" && form.days.length === 0) throw new Error("Choose at least one day");
    const request = {
      name: form.name.trim(),
      keyPattern: form.keyPattern.trim(),
      timezone: form.timezone.trim(),
      priority: Number(form.priority),
      limits: { ...schedule?.limits, capacity: Number(form.capacity), refillRate: Number(form.refillRate) },
      ...times(),
    } as ScheduleRequest;
    await (schedule ? rateLimiterApi.updateSchedule(schedule.name, request) : rateLimiterApi.createSchedule(request));
    return `${request.name} saved`;
  };

  return (
    <FormDialog
      {...dialog}
      title={schedule ? `Edit ${schedule.name}` : "Add a schedule"}
      description="While it is in force, its limit replaces the normal one."
      action="Save schedule"
      failure="The schedule was not saved"
      save={save}
    >
      <Pair>
        <Field id="schedule-name" label="Name" value={form.name} onChange={set("name")} placeholder="office-hours" disabled={!!schedule} />
        <Field id="schedule-key" label="Key or pattern" value={form.keyPattern} onChange={set("keyPattern")} placeholder="api:*" />
      </Pair>
      <Choice
        id="schedule-mode"
        label="When"
        value={mode}
        onChange={setMode}
        options={{ weekly: "On days of the week", once: "Once", cron: "Cron expression" }}
      />
      {mode === "weekly" && (
        <>
          <ToggleGroup
            type="multiple"
            variant="outline"
            size="sm"
            aria-label="Days"
            className="flex-wrap justify-start"
            value={form.days}
            onValueChange={set("days")}
          >
            {DAYS.map((day) => (
              <ToggleGroupItem key={day} value={day}>
                {day[0] + day.slice(1).toLowerCase()}
              </ToggleGroupItem>
            ))}
          </ToggleGroup>
          <Pair>
            <Field id="schedule-from" label="From" type="time" value={form.from} onChange={set("from")} />
            <Field id="schedule-to" label="To" type="time" value={form.to} onChange={set("to")} />
          </Pair>
        </>
      )}
      {mode === "cron" && (
        <Pair>
          <Field id="schedule-cron" label="Starts (second, minute, hour, day, month, weekday)" value={form.cron} onChange={set("cron")} placeholder="0 0 9 1 * *" />
          <Field id="schedule-duration" label="Lasts, in minutes" type="number" min={1} value={form.duration} onChange={set("duration")} />
        </Pair>
      )}
      {mode === "once" ? (
        <Pair>
          <Field id="schedule-start" label="Start, your local time" type="datetime-local" value={form.start} onChange={set("start")} />
          <Field id="schedule-end" label="End, your local time" type="datetime-local" value={form.end} onChange={set("end")} />
        </Pair>
      ) : (
        <Field id="schedule-zone" label="Time zone" value={form.timezone} onChange={set("timezone")} placeholder="Europe/Berlin" />
      )}
      <div className="grid gap-4 sm:grid-cols-3">
        <Field id="schedule-capacity" label="Capacity" type="number" min={0} value={form.capacity} onChange={set("capacity")} />
        <Field id="schedule-refill" label="Refill per second" type="number" min={0} value={form.refillRate} onChange={set("refillRate")} />
        <Field id="schedule-priority" label="Priority" type="number" value={form.priority} onChange={set("priority")} />
      </div>
    </FormDialog>
  );
};

const DURATIONS = { PT15M: "15 minutes", PT1H: "1 hour", PT6H: "6 hours", PT24H: "24 hours" };

export const EmergencyDialog = (dialog: DialogProps) => {
  const [keyPattern, setKeyPattern] = useState("*");
  const [duration, setDuration] = useState("PT1H");
  const [capacity, setCapacity] = useState("100");
  const [refillRate, setRefillRate] = useState("10");

  return (
    <FormDialog
      {...dialog}
      title="Set an emergency limit"
      description="Takes effect within 5 seconds and ends by itself. Use it to slow down an attack."
      action="Set emergency limit"
      failure="The emergency limit was not set"
      save={async () => {
        await rateLimiterApi.createEmergencySchedule({
          keyPattern: keyPattern.trim(),
          duration,
          capacity: Number(capacity),
          refillRate: Number(refillRate),
        });
        return "Emergency limit set";
      }}
    >
      <Field id="emergency-key" label="Key or pattern, * means every key" value={keyPattern} onChange={setKeyPattern} />
      <Choice id="emergency-duration" label="Ends after" value={duration} onChange={setDuration} options={DURATIONS} />
      <Pair>
        <Field id="emergency-capacity" label="Capacity" type="number" min={0} value={capacity} onChange={setCapacity} />
        <Field id="emergency-refill" label="Refill per second" type="number" min={0} value={refillRate} onChange={setRefillRate} />
      </Pair>
    </FormDialog>
  );
};
