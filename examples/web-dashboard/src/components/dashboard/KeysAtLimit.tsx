import { Link } from "@/lib/router";
import { Section } from "@/components/Section";
import { SplitBar } from "@/components/SplitBar";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table";
import { algorithmName, formatPercent } from "@/lib/format";
import type { ActiveKey, SystemMetrics } from "@/services/rateLimiterApi";

const SHOWN = 6;

interface KeysAtLimitProps {
  metrics: SystemMetrics["keyMetrics"];
  keys: ActiveKey[];
}

export const KeysAtLimit = ({ metrics, keys }: KeysAtLimitProps) => {
  const details = new Map(keys.map((k) => [k.key, k]));
  const rows = Object.entries(metrics)
    .sort(([, a], [, b]) => b.deniedRequests - a.deniedRequests || b.allowedRequests - a.allowedRequests)
    .slice(0, SHOWN);

  return (
    <Section
      title="Keys with the most rejections"
      actions={
        <Link to="/api-keys" className="rounded text-sm text-muted-foreground hover:text-foreground">
          All keys
        </Link>
      }
    >
      {rows.length === 0 ? (
        <p className="text-muted-foreground">
          No requests yet. A key shows up here with its first call to <code>/api/ratelimit/check</code>.
        </p>
      ) : (
        <Table>
          <TableHeader>
            <TableRow>
              <TableHead>Key</TableHead>
              <TableHead className="hidden sm:table-cell">Limit</TableHead>
              <TableHead className="w-[30%]">Allowed and rejected</TableHead>
              <TableHead className="text-right">Rejected</TableHead>
            </TableRow>
          </TableHeader>
          <TableBody>
            {rows.map(([key, metric]) => {
              const detail = details.get(key);
              return (
                <TableRow key={key}>
                  <TableCell className="max-w-48 truncate font-medium" title={key}>
                    {key}
                  </TableCell>
                  <TableCell className="hidden sm:table-cell">
                    {detail ? (
                      <>
                        {detail.capacity.toLocaleString()}{" "}
                        <span className="text-muted-foreground">{algorithmName(detail.algorithm)}</span>
                      </>
                    ) : (
                      <span className="text-muted-foreground">Not active</span>
                    )}
                  </TableCell>
                  <TableCell>
                    <SplitBar allowed={metric.allowedRequests} rejected={metric.deniedRequests} />
                    <span className="mt-1 block text-sm text-muted-foreground">
                      {metric.allowedRequests.toLocaleString()} / {metric.deniedRequests.toLocaleString()}
                    </span>
                  </TableCell>
                  <TableCell className="text-right font-medium">
                    {formatPercent(metric.deniedRequests, metric.allowedRequests + metric.deniedRequests)}
                  </TableCell>
                </TableRow>
              );
            })}
          </TableBody>
        </Table>
      )}
    </Section>
  );
};
