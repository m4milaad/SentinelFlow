import { useCallback, useEffect, useState } from "react";
import { FilePlus2, Plus, Trash2 } from "lucide-react";
import { toast } from "sonner";
import { ConfirmDialog } from "@/components/ConfirmDialog";
import { ReportExport } from "@/components/ReportExport";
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
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from "@/components/ui/select";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table";
import { rateLimiterApi } from "@/services/rateLimiterApi";
import type { ReportFrequency, ReportSchedule, SavedReport } from "@/types/management";

const frequencies: Record<ReportFrequency, string> = {
  DAILY: "Every day, about the day before",
  WEEKLY: "Every Monday, about the week before",
  MONTHLY: "On the 1st, about the month before",
};

const dateTime = (iso: string) => new Date(iso).toLocaleString(undefined, { dateStyle: "medium", timeStyle: "short" });
const hourName = (hour: number) => new Date(2000, 0, 1, hour).toLocaleTimeString(undefined, { hour: "numeric", minute: "2-digit" });
const message = (error: unknown) => (error instanceof Error ? error.message : undefined);

const ScheduleDialog = ({ onClose, onSaved }: { onClose: () => void; onSaved: () => void }) => {
  const [name, setName] = useState("Weekly traffic");
  const [frequency, setFrequency] = useState<ReportFrequency>("WEEKLY");
  const [hour, setHour] = useState(8);
  const [saving, setSaving] = useState(false);
  const { timeZone } = Intl.DateTimeFormat().resolvedOptions();

  const submit = async (e: React.FormEvent) => {
    e.preventDefault();
    setSaving(true);
    try {
      await rateLimiterApi.addReportSchedule({ name: name.trim(), frequency, hour, timeZone });
      toast.success(`${name.trim()} scheduled`);
      onSaved();
    } catch (error) {
      console.error("Failed to schedule the report:", error);
      toast.error("The report was not scheduled", { description: message(error) });
      setSaving(false);
    }
  };

  return (
    <Dialog open onOpenChange={(open) => !open && onClose()}>
      <DialogContent>
        <DialogHeader>
          <DialogTitle>Schedule a report</DialogTitle>
          <DialogDescription>The server makes it, also while nobody has this page open. You download it here.</DialogDescription>
        </DialogHeader>
        <form onSubmit={submit} className="space-y-5">
          <div className="space-y-2">
            <Label htmlFor="report-name">Name</Label>
            <Input
              id="report-name"
              value={name}
              onChange={(e) => setName(e.target.value)}
              pattern=".*\S.*"
              maxLength={100}
              required
              autoComplete="off"
            />
          </div>
          <div className="space-y-2">
            <Label htmlFor="report-frequency">When</Label>
            <Select value={frequency} onValueChange={(value) => setFrequency(value as ReportFrequency)}>
              <SelectTrigger id="report-frequency">
                <SelectValue />
              </SelectTrigger>
              <SelectContent>
                {Object.entries(frequencies).map(([value, label]) => (
                  <SelectItem key={value} value={value}>
                    {label}
                  </SelectItem>
                ))}
              </SelectContent>
            </Select>
          </div>
          <div className="space-y-2">
            <Label htmlFor="report-hour">Time</Label>
            <Select value={String(hour)} onValueChange={(value) => setHour(Number(value))}>
              <SelectTrigger id="report-hour" aria-describedby="report-zone">
                <SelectValue />
              </SelectTrigger>
              <SelectContent>
                {Array.from({ length: 24 }, (_, value) => (
                  <SelectItem key={value} value={String(value)}>
                    {hourName(value)}
                  </SelectItem>
                ))}
              </SelectContent>
            </Select>
            <p id="report-zone" className="text-sm text-muted-foreground">
              In your time zone, {timeZone}
            </p>
          </div>
          <DialogFooter>
            <Button type="button" variant="outline" onClick={onClose}>
              Cancel
            </Button>
            <Button type="submit" disabled={saving}>
              Schedule report
            </Button>
          </DialogFooter>
        </form>
      </DialogContent>
    </Dialog>
  );
};

export const ScheduledReports = () => {
  const [schedules, setSchedules] = useState<ReportSchedule[]>([]);
  const [reports, setReports] = useState<SavedReport[]>([]);
  const [failed, setFailed] = useState(false);
  const [adding, setAdding] = useState(false);
  const [deleting, setDeleting] = useState<{ name: string; kind: "schedule" | "report"; remove: () => Promise<void> } | null>(null);

  const load = useCallback(async () => {
    try {
      const [loadedSchedules, loadedReports] = await Promise.all([
        rateLimiterApi.getReportSchedules(),
        rateLimiterApi.getSavedReports(),
      ]);
      setSchedules(loadedSchedules);
      setReports(loadedReports);
      setFailed(false);
    } catch (error) {
      console.error("Failed to load the scheduled reports:", error);
      setFailed(true);
    }
  }, []);

  useEffect(() => {
    void load();
    const interval = setInterval(load, 30_000);
    return () => clearInterval(interval);
  }, [load]);

  const change = async (action: () => Promise<unknown>, done: string, problem: string) => {
    try {
      await action();
      toast.success(done);
    } catch (error) {
      console.error(problem, error);
      toast.error(problem, { description: message(error) });
    }
    void load();
  };

  return (
    <Section
      title="Scheduled reports"
      description="The server keeps the last 100 reports."
      actions={
        <Button variant="outline" onClick={() => setAdding(true)}>
          <Plus aria-hidden="true" />
          Schedule a report
        </Button>
      }
    >
      {failed && <p role="alert" className="mb-4 text-sm">The reports could not be loaded. Trying again every 30 seconds.</p>}
      {schedules.length + reports.length === 0 && !failed && (
        <p className="text-sm text-muted-foreground">No reports yet. Schedule one to get the numbers every day, week or month.</p>
      )}
      {schedules.length > 0 && (
        <ul className="mb-6 divide-y" aria-label="Schedules">
          {schedules.map((schedule) => (
            <li key={schedule.id} className="flex flex-wrap items-center gap-x-4 gap-y-2 py-3 text-sm">
              <span className="min-w-0 flex-1">
                <span className="block break-words font-medium">{schedule.name}</span>
                <span className="text-muted-foreground">
                  {frequencies[schedule.frequency]}. Next one {dateTime(schedule.nextRunAt)}
                </span>
              </span>
              <Button
                variant="outline"
                size="sm"
                onClick={() =>
                  change(
                    () => rateLimiterApi.runReportSchedule(schedule.id),
                    `${schedule.name} made`,
                    `${schedule.name} was not made`,
                  )
                }
              >
                <FilePlus2 aria-hidden="true" />
                Make now
              </Button>
              <Button
                variant="ghost"
                size="icon"
                aria-label={`Delete the schedule ${schedule.name}`}
                onClick={() =>
                  setDeleting({
                    name: schedule.name,
                    kind: "schedule",
                    remove: () => rateLimiterApi.deleteReportSchedule(schedule.id),
                  })
                }
              >
                <Trash2 aria-hidden="true" />
              </Button>
            </li>
          ))}
        </ul>
      )}
      {reports.length > 0 && (
        <Table>
          <TableHeader>
            <TableRow>
              <TableHead>Report</TableHead>
              <TableHead className="hidden sm:table-cell">Period</TableHead>
              <TableHead className="hidden text-right md:table-cell">Allowed</TableHead>
              <TableHead className="hidden text-right md:table-cell">Rejected</TableHead>
              <TableHead>
                <span className="sr-only">Actions</span>
              </TableHead>
            </TableRow>
          </TableHeader>
          <TableBody>
            {reports.map(({ id, name, createdAt, report }) => (
              <TableRow key={id}>
                <TableCell>
                  <span className="break-words font-medium">{name}</span>
                  <span className="block text-sm text-muted-foreground">Made {dateTime(createdAt)}</span>
                </TableCell>
                <TableCell className="hidden text-muted-foreground sm:table-cell">
                  {dateTime(report.from)} to {dateTime(report.to)}
                </TableCell>
                <TableCell className="hidden text-right md:table-cell">{report.totals.allowed.toLocaleString()}</TableCell>
                <TableCell className="hidden text-right md:table-cell">{report.totals.rejected.toLocaleString()}</TableCell>
                <TableCell className="py-1">
                  <div className="flex justify-end gap-2">
                    <ReportExport report={report} label={`${name}, made ${dateTime(createdAt)}`} />
                    <Button
                      variant="ghost"
                      size="icon"
                      aria-label={`Delete the report ${name}, made ${dateTime(createdAt)}`}
                      onClick={() => setDeleting({ name, kind: "report", remove: () => rateLimiterApi.deleteSavedReport(id) })}
                    >
                      <Trash2 aria-hidden="true" />
                    </Button>
                  </div>
                </TableCell>
              </TableRow>
            ))}
          </TableBody>
        </Table>
      )}
      {adding && (
        <ScheduleDialog
          onClose={() => setAdding(false)}
          onSaved={() => {
            setAdding(false);
            void load();
          }}
        />
      )}
      {deleting && (
        <ConfirmDialog
          title={`Delete the ${deleting.kind} ${deleting.name}?`}
          description={
            deleting.kind === "schedule"
              ? "No more reports are made for it. The ones already made stay."
              : "This cannot be undone. Export it first if you still need it."
          }
          action={`Delete ${deleting.kind}`}
          onConfirm={() => change(deleting.remove, `${deleting.name} deleted`, `${deleting.name} was not deleted`)}
          onClose={() => setDeleting(null)}
        />
      )}
    </Section>
  );
};
