import { useEffect, useState } from "react";
import { Pause, Pencil, Play, Plus, Siren, Trash2 } from "lucide-react";
import { toast } from "sonner";
import { PageHeader } from "@/components/layout/PageHeader";
import { EmergencyScheduleForm } from "@/components/scheduling/EmergencyScheduleForm";
import { ScheduleForm } from "@/components/scheduling/ScheduleForm";
import { Section } from "@/components/Section";
import { StatCard } from "@/components/StatCard";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table";
import { rateLimiterApi, type ScheduleResponse } from "@/services/rateLimiterApi";

const status = (schedule: ScheduleResponse) =>
  !schedule.enabled ? "Paused" : schedule.active ? "In force" : "Waiting";

const dateTime = (iso: string) => new Date(iso).toLocaleString(undefined, { dateStyle: "medium", timeStyle: "short" });

const Scheduling = () => {
  const [loading, setLoading] = useState(true);
  const [schedules, setSchedules] = useState<ScheduleResponse[]>([]);
  const [showCreateDialog, setShowCreateDialog] = useState(false);
  const [showEmergencyDialog, setShowEmergencyDialog] = useState(false);
  const [editingSchedule, setEditingSchedule] = useState<ScheduleResponse | null>(null);

  const loadSchedules = async () => {
    try {
      const data = await rateLimiterApi.getSchedules();
      setSchedules(data);
      setLoading(false);
    } catch (error) {
      console.error('Failed to load schedules:', error);
      toast.error('The schedules could not be loaded');
      setLoading(false);
    }
  };

  useEffect(() => {
    void loadSchedules();
  }, []);

  const handleCreateSchedule = () => {
    setEditingSchedule(null);
    setShowCreateDialog(true);
  };

  const handleEditSchedule = (schedule: ScheduleResponse) => {
    setEditingSchedule(schedule);
    setShowCreateDialog(true);
  };

  const handleDeleteSchedule = async (name: string) => {
    if (!confirm(`Delete the schedule ${name}? Its limits stop applying right away.`)) {
      return;
    }

    try {
      await rateLimiterApi.deleteSchedule(name);
      toast.success(`${name} deleted`);
      void loadSchedules();
    } catch (error) {
      console.error('Failed to delete schedule:', error);
      toast.error('The schedule was not deleted');
    }
  };

  const handleToggleSchedule = async (schedule: ScheduleResponse) => {
    try {
      if (schedule.enabled) {
        await rateLimiterApi.deactivateSchedule(schedule.name);
        toast.success(`${schedule.name} paused`);
      } else {
        await rateLimiterApi.activateSchedule(schedule.name);
        toast.success(`${schedule.name} resumed`);
      }
      void loadSchedules();
    } catch (error) {
      console.error('Failed to toggle schedule:', error);
      toast.error('The schedule was not changed');
    }
  };

  return (
    <>
      <PageHeader
        title="Scheduling"
        description="Limits that only apply at certain times. While a schedule is in force, it comes before the normal limits."
        actions={
          <>
            <Button variant="outline" onClick={() => setShowEmergencyDialog(true)}>
              <Siren className="text-denied" aria-hidden="true" />
              Set emergency limit
            </Button>
            <Button onClick={handleCreateSchedule}>
              <Plus aria-hidden="true" />
              Add a schedule
            </Button>
          </>
        }
      />

      <div className="grid gap-4 md:grid-cols-3">
        {["In force", "Waiting", "Paused"].map((name) => (
          <StatCard key={name} label={name} value={schedules.filter((s) => status(s) === name).length} />
        ))}
      </div>

      <Section title="Schedules">
        {loading ? (
          <p className="text-sm text-muted-foreground">Loading schedules</p>
        ) : schedules.length === 0 ? (
          <p className="max-w-[60ch] text-sm text-muted-foreground">
            No schedules yet. Add one, for example to allow more requests during office hours.
          </p>
        ) : (
          <Table>
            <TableHeader>
              <TableRow>
                <TableHead>Schedule</TableHead>
                <TableHead>Status</TableHead>
                <TableHead className="hidden md:table-cell">When</TableHead>
                <TableHead className="hidden text-right lg:table-cell">Priority</TableHead>
                <TableHead>
                  <span className="sr-only">Actions</span>
                </TableHead>
              </TableRow>
            </TableHeader>
            <TableBody>
              {schedules.map((schedule) => (
                <TableRow key={schedule.name}>
                  <TableCell className="break-all">
                    <span className="block font-medium">{schedule.name}</span>
                    <span className="text-sm text-muted-foreground">for {schedule.keyPattern}</span>
                  </TableCell>
                  <TableCell>
                    <Badge variant={status(schedule) === "In force" ? "default" : "secondary"}>{status(schedule)}</Badge>
                  </TableCell>
                  <TableCell className="hidden text-sm md:table-cell">
                    {schedule.cronExpression ? (
                      <>
                        <code>{schedule.cronExpression}</code>
                        <span className="block text-muted-foreground">{schedule.timezone}</span>
                      </>
                    ) : (
                      schedule.startTime &&
                      schedule.endTime && (
                        <>
                          {dateTime(schedule.startTime)}
                          <span className="block text-muted-foreground">until {dateTime(schedule.endTime)}</span>
                        </>
                      )
                    )}
                  </TableCell>
                  <TableCell className="hidden text-right lg:table-cell">{schedule.priority}</TableCell>
                  <TableCell className="whitespace-nowrap py-1 text-right">
                    <Button
                      variant="ghost"
                      size="icon"
                      aria-label={`${schedule.enabled ? "Pause" : "Resume"} ${schedule.name}`}
                      onClick={() => handleToggleSchedule(schedule)}
                    >
                      {schedule.enabled ? <Pause aria-hidden="true" /> : <Play aria-hidden="true" />}
                    </Button>
                    <Button
                      variant="ghost"
                      size="icon"
                      aria-label={`Edit ${schedule.name}`}
                      onClick={() => handleEditSchedule(schedule)}
                    >
                      <Pencil aria-hidden="true" />
                    </Button>
                    <Button
                      variant="ghost"
                      size="icon"
                      aria-label={`Delete ${schedule.name}`}
                      onClick={() => handleDeleteSchedule(schedule.name)}
                    >
                      <Trash2 aria-hidden="true" />
                    </Button>
                  </TableCell>
                </TableRow>
              ))}
            </TableBody>
          </Table>
        )}
      </Section>

      {showCreateDialog && (
        <ScheduleForm
          schedule={editingSchedule}
          onClose={() => {
            setShowCreateDialog(false);
            setEditingSchedule(null);
          }}
          onSuccess={() => {
            setShowCreateDialog(false);
            setEditingSchedule(null);
            void loadSchedules();
          }}
        />
      )}

      {showEmergencyDialog && (
        <EmergencyScheduleForm
          onClose={() => setShowEmergencyDialog(false)}
          onSuccess={() => {
            setShowEmergencyDialog(false);
            void loadSchedules();
          }}
        />
      )}
    </>
  );
};

export default Scheduling;
