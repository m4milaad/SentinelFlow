import { useState } from "react";
import { Dialog, DialogContent, DialogDescription, DialogHeader, DialogTitle } from "@/components/ui/dialog";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from "@/components/ui/select";
import { toast } from "sonner";
import { rateLimiterApi, ScheduleResponse } from "@/services/rateLimiterApi";
import { ScheduleRequest, ScheduleType } from "@/types/scheduling";

interface ScheduleFormProps {
  schedule: ScheduleResponse | null;
  onClose: () => void;
  onSuccess: () => void;
}

/** Value for a datetime-local input, which has no time zone and means local time */
const toLocalInput = (iso: string) => {
  const date = new Date(iso);
  return new Date(date.getTime() - date.getTimezoneOffset() * 60_000).toISOString().slice(0, 16);
};

export const ScheduleForm = ({ schedule, onClose, onSuccess }: ScheduleFormProps) => {
  const [formData, setFormData] = useState<ScheduleRequest>({
    name: schedule?.name || '',
    keyPattern: schedule?.keyPattern || '',
    type: (schedule?.type as ScheduleType) || 'RECURRING',
    cronExpression: schedule?.cronExpression || '0 0 9-17 * * MON-FRI',
    timezone: schedule?.timezone || 'UTC',
    startTime: schedule?.startTime || '',
    endTime: schedule?.endTime || '',
    limits: schedule?.limits ?? {
      capacity: 100,
      refillRate: 10,
      algorithm: 'TOKEN_BUCKET',
    },
    fallbackLimits: schedule ? schedule.fallbackLimits : {
      capacity: 10,
      refillRate: 2,
      algorithm: 'TOKEN_BUCKET',
    },
    transition: schedule?.transition,
    priority: schedule?.priority || 0,
  });

  const [loading, setLoading] = useState(false);

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    setLoading(true);

    try {
      if (schedule) {
        await rateLimiterApi.updateSchedule(schedule.name, formData);
        toast.success(`${formData.name} saved`);
      } else {
        await rateLimiterApi.createSchedule(formData);
        toast.success(`${formData.name} saved`);
      }
      onSuccess();
    } catch (error) {
      console.error('Failed to save schedule:', error);
      toast.error('The schedule was not saved');
    } finally {
      setLoading(false);
    }
  };

  const handleChange = <K extends keyof ScheduleRequest>(field: K, value: ScheduleRequest[K]) => {
    setFormData(prev => ({ ...prev, [field]: value }));
  };

  const handleLimitsChange = <K extends keyof ScheduleRequest['limits']>(
    field: K,
    value: ScheduleRequest['limits'][K]
  ) => {
    setFormData(prev => ({
      ...prev,
      limits: { ...prev.limits, [field]: value },
    }));
  };

  return (
    <Dialog open onOpenChange={onClose}>
      <DialogContent className="max-w-2xl max-h-[90vh] overflow-y-auto">
        <DialogHeader>
          <DialogTitle>{schedule ? `Edit ${schedule.name}` : 'Add a schedule'}</DialogTitle>
          <DialogDescription>
            While it is in force, its limit replaces the normal one.
          </DialogDescription>
        </DialogHeader>

        <form onSubmit={handleSubmit} className="space-y-4">
          {/* Basic Info */}
          <div className="grid gap-4 md:grid-cols-2">
            <div className="space-y-2">
              <Label htmlFor="name">Name</Label>
              <Input
                id="name"
                value={formData.name}
                onChange={(e) => handleChange('name', e.target.value)}
                placeholder="office-hours"
                required
                disabled={!!schedule}
              />
            </div>
            <div className="space-y-2">
              <Label htmlFor="keyPattern">Key or pattern</Label>
              <Input
                id="keyPattern"
                value={formData.keyPattern}
                onChange={(e) => handleChange('keyPattern', e.target.value)}
                placeholder="api:enterprise:*"
                required
              />
            </div>
          </div>

          {/* Schedule Type */}
          <div className="grid gap-4 md:grid-cols-2">
            <div className="space-y-2">
              <Label htmlFor="type">Repeats</Label>
              <Select 
                value={formData.type} 
                onValueChange={(value) => handleChange('type', value as ScheduleRequest['type'])}
              >
                <SelectTrigger id="type">
                  <SelectValue />
                </SelectTrigger>
                <SelectContent>
                  <SelectItem value="RECURRING">On a schedule (cron)</SelectItem>
                  <SelectItem value="ONE_TIME">Once</SelectItem>
                  <SelectItem value="EVENT_DRIVEN">For an event</SelectItem>
                </SelectContent>
              </Select>
            </div>
            <div className="space-y-2">
              <Label htmlFor="timezone">Time zone</Label>
              <Input
                id="timezone"
                value={formData.timezone}
                onChange={(e) => handleChange('timezone', e.target.value)}
                placeholder="UTC"
                required
              />
            </div>
          </div>

          {/* Type-specific fields */}
          {formData.type === 'RECURRING' && (
            <div className="space-y-2">
              <Label htmlFor="cronExpression">Cron expression</Label>
              <Input
                id="cronExpression"
                value={formData.cronExpression}
                onChange={(e) => handleChange('cronExpression', e.target.value)}
                placeholder="0 0 9-17 * * MON-FRI"
                required
              />
              <p className="text-sm text-muted-foreground mt-1">
                Second, minute, hour, day, month, day of week
              </p>
            </div>
          )}

          {(formData.type === 'ONE_TIME' || formData.type === 'EVENT_DRIVEN') && (
            <div className="grid gap-4 md:grid-cols-2">
              <div className="space-y-2">
                <Label htmlFor="startTime">Start, your local time</Label>
                <Input
                  id="startTime"
                  type="datetime-local"
                  value={formData.startTime ? toLocalInput(formData.startTime) : ''}
                  onChange={(e) => handleChange('startTime', e.target.value && new Date(e.target.value).toISOString())}
                  required
                />
              </div>
              <div className="space-y-2">
                <Label htmlFor="endTime">End, your local time</Label>
                <Input
                  id="endTime"
                  type="datetime-local"
                  value={formData.endTime ? toLocalInput(formData.endTime) : ''}
                  onChange={(e) => handleChange('endTime', e.target.value && new Date(e.target.value).toISOString())}
                  required
                />
              </div>
            </div>
          )}

          {/* Rate Limits */}
          <div>
            <h3 className="font-medium mb-2">Limit while in force</h3>
            <div className="grid gap-4 md:grid-cols-3">
              <div className="space-y-2">
                <Label htmlFor="capacity">Capacity</Label>
                <Input
                  id="capacity"
                  type="number"
                  value={formData.limits.capacity}
                  onChange={(e) => handleLimitsChange('capacity', parseInt(e.target.value))}
                  required
                />
              </div>
              <div className="space-y-2">
                <Label htmlFor="refillRate">Refill per second</Label>
                <Input
                  id="refillRate"
                  type="number"
                  value={formData.limits.refillRate}
                  onChange={(e) => handleLimitsChange('refillRate', parseInt(e.target.value))}
                  required
                />
              </div>
              <div className="space-y-2">
                <Label htmlFor="priority">Priority</Label>
                <Input
                  id="priority"
                  type="number"
                  value={formData.priority}
                  onChange={(e) => handleChange('priority', parseInt(e.target.value))}
                />
              </div>
            </div>
          </div>

          {/* Actions */}
          <div className="flex justify-end gap-2 pt-4">
            <Button type="button" variant="outline" onClick={onClose}>
              Cancel
            </Button>
            <Button type="submit" disabled={loading}>
              {loading ? 'Saving' : 'Save schedule'}
            </Button>
          </div>
        </form>
      </DialogContent>
    </Dialog>
  );
};
