import { useEffect, useState } from "react";
import { PageHeader } from "@/components/layout/PageHeader";
import { SearchInput } from "@/components/SearchInput";
import { Section } from "@/components/Section";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table";
import { rateLimiterApi } from "@/services/rateLimiterApi";
import type { Change } from "@/types/management";

const things: [RegExp, string][] = [
  [/^\/api\/ratelimit\/config\/default$/, "Default limit"],
  [/^(?:\/api\/ratelimit\/config\/(?:keys|patterns)|\/admin\/limits)\/(.+)$/, "Limit for"],
  [/^\/api\/ratelimit\/adaptive\/(.+)\/override$/, "Override for"],
  [/^\/api\/ratelimit\/geographic\/rules(?:\/(.+))?$/, "Country rule"],
  [/^\/api\/ratelimit\/schedule(?:\/([^/]+))?$/, "Schedule"],
  [/^\/admin\/api-keys(?:\/([^/]+))?$/, "API key"],
  [/^\/admin\/keys\/reset\?key=(.+)$/, "Counter reset for"],
  [/^\/admin\/abuse\/unblock(?:\/|\?key=)(.+)$/, "Unblocked"],
  [/^\/api\/alerts\/[^/]+\/test$/, "Alert test"],
  [/^\/api\/alerts(?:\/[^/]+)?$/, "Alert"],
];

/** The address for everything without a name of its own, so a new endpoint is listed as well. */
const title = ({ method, path }: Change) => {
  for (const [address, thing] of things) {
    const match = address.exec(path);
    if (match) return [thing, match[1], method === "DELETE" && "deleted"].filter(Boolean).join(" ");
  }
  return `${method} ${path}`;
};

const details = (sent: Change["sent"]) =>
  Object.entries(sent ?? {})
    .filter(([, value]) => value !== null)
    .map(([name, value]) => `${name}: ${typeof value === "string" ? value : JSON.stringify(value)}`)
    .join(", ");

const Changes = () => {
  const [changes, setChanges] = useState<Change[] | null>(null);
  const [failed, setFailed] = useState(false);
  const [search, setSearch] = useState("");

  useEffect(() => {
    const load = async () => {
      try {
        setChanges(await rateLimiterApi.getChanges());
        setFailed(false);
      } catch (error) {
        console.error("Failed to load the changes:", error);
        setFailed(true);
      }
    };
    void load();
    const interval = setInterval(load, 10_000);
    return () => clearInterval(interval);
  }, []);

  const rows = (changes ?? []).filter((change) =>
    `${change.user} ${title(change)} ${change.path} ${details(change.sent)}`.toLowerCase().includes(search.toLowerCase()),
  );

  return (
    <>
      <PageHeader title="Changes" description="Who changed which setting, and when. Passwords and secrets are left out." />
      <Section
        title="Latest changes"
        description="The newest 500. Changes that the server refused are not listed."
        actions={<SearchInput label="Find a change" value={search} onChange={setSearch} />}
      >
        {failed && (
          <p role="alert" className="mb-4 text-sm">
            The changes could not be loaded. Trying again every 10 seconds.
          </p>
        )}
        {!changes ? (
          !failed && <p className="text-sm text-muted-foreground">Loading changes</p>
        ) : rows.length === 0 ? (
          <p className="text-sm text-muted-foreground">
            {search ? `No change contains “${search}”.` : "No changes yet. Each saved setting shows up here with the person who saved it."}
          </p>
        ) : (
          <Table>
            <TableHeader>
              <TableRow>
                <TableHead>Time</TableHead>
                <TableHead>Person</TableHead>
                <TableHead>Change</TableHead>
                <TableHead className="hidden md:table-cell">Values</TableHead>
                <TableHead className="hidden lg:table-cell">Address</TableHead>
              </TableRow>
            </TableHeader>
            <TableBody>
              {rows.map((change, i) => (
                <TableRow key={`${change.at}-${i}`}>
                  <TableCell className="whitespace-nowrap text-muted-foreground">
                    {new Date(change.at).toLocaleString(undefined, { dateStyle: "short", timeStyle: "medium" })}
                  </TableCell>
                  <TableCell className="font-medium">{change.user}</TableCell>
                  <TableCell className="wrap-anywhere" title={`${change.method} ${change.path}`}>
                    {title(change)}
                    {change.status >= 500 && <span className="text-denied"> (failed, may be half done)</span>}
                  </TableCell>
                  <TableCell className="hidden wrap-anywhere text-muted-foreground md:table-cell">{details(change.sent)}</TableCell>
                  <TableCell className="hidden lg:table-cell">{change.address}</TableCell>
                </TableRow>
              ))}
            </TableBody>
          </Table>
        )}
      </Section>
    </>
  );
};

export default Changes;
