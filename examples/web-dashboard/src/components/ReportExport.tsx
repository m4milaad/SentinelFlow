import { Download } from "lucide-react";
import { Button } from "@/components/ui/button";
import {
  DropdownMenu,
  DropdownMenuContent,
  DropdownMenuItem,
  DropdownMenuTrigger,
} from "@/components/ui/dropdown-menu";
import { downloadCsv } from "@/lib/csv";
import { downloadJson } from "@/lib/download";
import { keyRows, trafficRows } from "@/lib/reports";
import type { TrafficReport } from "@/types/management";

/** @param label what is exported, for screen readers when several of these are on a page */
export const ReportExport = ({ report, label }: { report: TrafficReport; label?: string }) => {
  const period = `${report.from.slice(0, 10)}-to-${report.to.slice(0, 10)}`;
  return (
    <DropdownMenu>
      <DropdownMenuTrigger asChild>
        <Button variant="outline" aria-label={label && `Export ${label}`}>
          <Download aria-hidden="true" />
          Export
        </Button>
      </DropdownMenuTrigger>
      <DropdownMenuContent align="end">
        <DropdownMenuItem onSelect={() => downloadCsv(`traffic-${period}.csv`, trafficRows(report))}>
          Traffic over time as CSV
        </DropdownMenuItem>
        <DropdownMenuItem onSelect={() => downloadCsv(`keys-${period}.csv`, keyRows(report))}>
          Busiest keys as CSV
        </DropdownMenuItem>
        <DropdownMenuItem onSelect={() => downloadJson(`report-${period}.json`, report)}>
          Everything as JSON
        </DropdownMenuItem>
      </DropdownMenuContent>
    </DropdownMenu>
  );
};
