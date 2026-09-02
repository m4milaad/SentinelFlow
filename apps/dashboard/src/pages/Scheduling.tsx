import { useCallback, useEffect, useState } from "react";
import { Pause, Pencil, Play, Plus, Siren, Trash2 } from "lucide-react";
import { toast } from "sonner";
import { ConfirmDialog } from "@/components/ConfirmDialog";
import { PageHeader } from "@/components/layout/PageHeader";
import { EmergencyDialog, ScheduleDialog } from "@/components/scheduling/ScheduleDialogs";
import { Section } from "@/components/Section";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { limitText } from "@/lib/limits";
import { describeTimes } from "@/lib/schedules";
import { rateLimiterApi, type ScheduleResponse } from "@/services/rateLimiterApi";

type Open = { kind: "add" | "emergency" } | { kind: "edit" | "delete"; schedule: ScheduleResponse };

const Scheduling = () => {
  const [schedules, setSchedules] = useState<ScheduleResponse[] | null>(null);
  const [failed, setFailed] = useState(false);
  const [open, setOpen] = useState<Open | null>(null);

  const load = useCallback(async () => {
    try {
      setSchedules(await rateLimiterApi.getSchedules());
      setFailed(false);
    } catch (error) {
      console.error("Failed to load the schedules:", error);
      setFailed(true);
    }
  }, []);

  useEffect(() => {
    void load();
    const interval = setInterval(load, 10_000);
    return () => clearInterval(interval);
  }, [load]);

  const change = async (action: Promise<void>, done: string, failure: string) => {
    try {
      await action;
      toast.success(done);
    } catch (error) {
      console.error(`${failure}:`, error);
      toast.error(failure, { description: error instanceof Error ? error.message : undefined });
    }
    void load();
  };

  const pauseOrResume = ({ name, enabled }: ScheduleResponse) =>
    change(
      enabled ? rateLimiterApi.deactivateSchedule(name) : rateLimiterApi.activateSchedule(name),
      `${name} ${enabled ? "paused" : "resumed"}`,
      `${name} was not ${enabled ? "paused" : "resumed"}`,
    );

  const close = () => setOpen(null);
  const closeAndLoad = () => {
    close();
    void load();
  };

  const groups = [
    { title: "In force now", items: schedules?.filter((s) => s.active) ?? [] },
    { title: "Waiting for their time", items: schedules?.filter((s) => s.enabled && !s.active) ?? [] },
    { title: "Paused", items: schedules?.filter((s) => !s.enabled) ?? [] },
  ].filter((group) => group.items.length > 0);

  return (
    <>
      <PageHeader
        title="Scheduling"
        description="Limits that only apply at certain times. While a schedule is in force, it comes before the normal limits."
        actions={
          <>
            <Button variant="outline" onClick={() => setOpen({ kind: "emergency" })}>
              <Siren className="text-denied" aria-hidden="true" />
              Set emergency limit
            </Button>
            <Button onClick={() => setOpen({ kind: "add" })}>
              <Plus aria-hidden="true" />
              Add a schedule
            </Button>
          </>
        }
      />

      {failed && (
        <p role="alert" className="text-sm">
          The schedules could not be loaded. Trying again every 10 seconds.
        </p>
      )}
      {!schedules && !failed && <p className="text-sm text-muted-foreground">Loading schedules</p>}
      {schedules?.length === 0 && (
        <p className="max-w-[60ch] text-sm text-muted-foreground">
          No schedules yet. Add one, for example to allow more requests during office hours.
        </p>
      )}

      {groups.map(({ title, items }) => (
        <Section key={title} title={title}>
          <ul className="divide-y" aria-label={title}>
            {items.map((schedule) => (
              <li key={schedule.name} className="flex flex-wrap items-center gap-x-4 gap-y-2 py-3 text-sm">
                <span className="min-w-0 flex-1 basis-60">
                  <span className="block font-medium wrap-anywhere">{schedule.name}</span>
                  <span className="block text-muted-foreground wrap-anywhere">{describeTimes(schedule)}</span>
                </span>
                <span className="min-w-0 basis-52">
                  <code className="block wrap-anywhere">{schedule.keyPattern}</code>
                  <span className="text-muted-foreground">
                    {limitText({ algorithm: "TOKEN_BUCKET", ...schedule.limits })}
                  </span>
                </span>
                {schedule.priority !== 0 && <Badge variant="secondary">Priority {schedule.priority}</Badge>}
                <span className="flex">
                  <Button
                    variant="ghost"
                    size="icon"
                    aria-label={`${schedule.enabled ? "Pause" : "Resume"} ${schedule.name}`}
                    onClick={() => pauseOrResume(schedule)}
                  >
                    {schedule.enabled ? <Pause aria-hidden="true" /> : <Play aria-hidden="true" />}
                  </Button>
                  <Button variant="ghost" size="icon" aria-label={`Edit ${schedule.name}`} onClick={() => setOpen({ kind: "edit", schedule })}>
                    <Pencil aria-hidden="true" />
                  </Button>
                  <Button variant="ghost" size="icon" aria-label={`Delete ${schedule.name}`} onClick={() => setOpen({ kind: "delete", schedule })}>
                    <Trash2 aria-hidden="true" />
                  </Button>
                </span>
              </li>
            ))}
          </ul>
        </Section>
      ))}

      {open?.kind === "emergency" && <EmergencyDialog onClose={close} onSaved={closeAndLoad} />}
      {open?.kind === "add" && <ScheduleDialog schedule={null} onClose={close} onSaved={closeAndLoad} />}
      {open?.kind === "edit" && <ScheduleDialog schedule={open.schedule} onClose={close} onSaved={closeAndLoad} />}
      {open?.kind === "delete" && (
        <ConfirmDialog
          title={`Delete ${open.schedule.name}?`}
          description="Its limits stop applying right away."
          action="Delete schedule"
          onConfirm={() => change(rateLimiterApi.deleteSchedule(open.schedule.name), `${open.schedule.name} deleted`, "The schedule was not deleted")}
          onClose={close}
        />
      )}
    </>
  );
};

export default Scheduling;
