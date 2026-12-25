import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table";
import { cn } from "@/lib/utils";
import type { AccessLogEntry } from "@/types/management";
import { outcomes } from "./outcomes";

interface AccessLogTableProps {
  entries: AccessLogEntry[];
  /** Leave out to hide the API key column */
  nameOf?: (apiKeyId: string | null) => string;
}

export const AccessLogTable = ({ entries, nameOf }: AccessLogTableProps) => (
  <Table>
    <TableHeader>
      <TableRow>
        <TableHead>Time</TableHead>
        <TableHead>Outcome</TableHead>
        <TableHead>Key</TableHead>
        {nameOf && <TableHead className="hidden md:table-cell">API key</TableHead>}
        <TableHead className="hidden sm:table-cell">Address</TableHead>
        <TableHead className="hidden text-right lg:table-cell">Tokens</TableHead>
        <TableHead className="hidden text-right lg:table-cell">Duration</TableHead>
      </TableRow>
    </TableHeader>
    <TableBody>
      {entries.map((entry, i) => (
        <TableRow key={`${entry.at}-${i}`}>
          <TableCell className="whitespace-nowrap text-muted-foreground">
            {new Date(entry.at).toLocaleString(undefined, { dateStyle: "short", timeStyle: "medium" })}
          </TableCell>
          <TableCell className="whitespace-nowrap">
            <span className="flex items-center gap-2">
              <span className={cn("h-2 w-2 rounded-full", outcomes[entry.status]?.dot)} aria-hidden="true" />
              {outcomes[entry.status]?.label ?? entry.status}
            </span>
          </TableCell>
          <TableCell className="break-all font-medium">{entry.key}</TableCell>
          {nameOf && <TableCell className="hidden md:table-cell">{nameOf(entry.apiKeyId)}</TableCell>}
          <TableCell className="hidden sm:table-cell">{entry.address}</TableCell>
          <TableCell className="hidden text-right lg:table-cell">{entry.tokens}</TableCell>
          <TableCell className="hidden text-right lg:table-cell">
            {entry.milliseconds.toLocaleString(undefined, { maximumFractionDigits: 1 })} ms
          </TableCell>
        </TableRow>
      ))}
    </TableBody>
  </Table>
);
