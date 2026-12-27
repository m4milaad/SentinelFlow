import { useState } from "react";
import { Button } from "@/components/ui/button";
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from "@/components/ui/dialog";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table";
import { algorithmName } from "@/lib/format";
import type { LimitEntry, ParsedLimits } from "@/lib/limitFiles";
import type { RateLimiterConfig } from "@/services/rateLimiterApi";

const MAX_PROBLEMS = 10;

interface ImportLimitsDialogProps extends ParsedLimits {
  /** File or template the limits come from */
  source: string;
  config: RateLimiterConfig;
  onImport: (entries: LimitEntry[]) => Promise<void>;
  onClose: () => void;
}

/** Shows what an import would change, before it changes anything. */
export const ImportLimitsDialog = ({ source, entries, problems, config, onImport, onClose }: ImportLimitsDialogProps) => {
  const [saving, setSaving] = useState(false);
  const exists = ({ kind, name }: LimitEntry) =>
    name in ((kind === "key" ? config.keyConfigs : config.patternConfigs) ?? {});
  const replaced = entries.filter(exists).length;
  const amount = `${entries.length} ${entries.length === 1 ? "limit" : "limits"}`;

  return (
    <Dialog open onOpenChange={(open) => !open && !saving && onClose()}>
      <DialogContent className="max-h-[90dvh] max-w-2xl overflow-y-auto">
        <DialogHeader>
          <DialogTitle className="break-words">
            {problems.length > 0 ? `${source} was not imported` : `Add ${amount} from ${source}?`}
          </DialogTitle>
          <DialogDescription>
            {problems.length > 0
              ? "Fix this in the file and import it again. Nothing was changed."
              : `${replaced === 0 ? "None of your limits are replaced." : `${replaced} of them replace a limit you have.`} The default limit stays as it is.`}
          </DialogDescription>
        </DialogHeader>
        {problems.length > 0 ? (
          <ul className="list-disc space-y-1 pl-5 text-sm" role="alert">
            {problems.slice(0, MAX_PROBLEMS).map((problem) => (
              <li key={problem} className="break-words">{problem}</li>
            ))}
            {problems.length > MAX_PROBLEMS && <li>And {problems.length - MAX_PROBLEMS} more</li>}
          </ul>
        ) : (
          <div className="max-h-80 overflow-y-auto">
            <Table>
              <TableHeader>
                <TableRow>
                  <TableHead>Key or pattern</TableHead>
                  <TableHead className="text-right">Capacity</TableHead>
                  <TableHead className="text-right">Refill per second</TableHead>
                  <TableHead className="hidden sm:table-cell">Algorithm</TableHead>
                  <TableHead>Change</TableHead>
                </TableRow>
              </TableHeader>
              <TableBody>
                {entries.map((entry) => (
                  <TableRow key={`${entry.kind} ${entry.name}`}>
                    <TableCell className="break-all font-medium">
                      {entry.name}
                      {entry.testMode && <span className="block text-sm font-normal text-caution">Only tested</span>}
                    </TableCell>
                    <TableCell className="text-right">{entry.capacity.toLocaleString()}</TableCell>
                    <TableCell className="text-right">{entry.refillRate.toLocaleString()}</TableCell>
                    <TableCell className="hidden sm:table-cell">{algorithmName(entry.algorithm)}</TableCell>
                    <TableCell>{exists(entry) ? "Replaced" : "New"}</TableCell>
                  </TableRow>
                ))}
              </TableBody>
            </Table>
          </div>
        )}
        <DialogFooter>
          <Button variant="outline" onClick={onClose} disabled={saving}>
            {problems.length > 0 ? "Close" : "Cancel"}
          </Button>
          {problems.length === 0 && (
            <Button
              disabled={saving}
              onClick={async () => {
                setSaving(true);
                await onImport(entries);
                onClose();
              }}
            >
              {saving ? "Adding limits" : "Add limits"}
            </Button>
          )}
        </DialogFooter>
      </DialogContent>
    </Dialog>
  );
};
