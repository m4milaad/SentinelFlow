import { useCallback, useEffect, useState } from "react";
import { toast } from "sonner";
import { PageHeader } from "@/components/layout/PageHeader";
import { SearchInput } from "@/components/SearchInput";
import { Section } from "@/components/Section";
import { Button } from "@/components/ui/button";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table";
import { rateLimiterApi } from "@/services/rateLimiterApi";
import type { BlockedKey } from "@/types/management";

const time = (iso: string) => new Date(iso).toLocaleTimeString(undefined, { hour: "numeric", minute: "2-digit" });

const Blocked = () => {
  const [blocked, setBlocked] = useState<BlockedKey[] | null>(null);
  const [enabled, setEnabled] = useState(true);
  const [failed, setFailed] = useState(false);
  const [search, setSearch] = useState("");

  const load = useCallback(async () => {
    try {
      const answer = await rateLimiterApi.getBlockedKeys();
      setBlocked(answer.blockedKeys);
      setEnabled(answer.enabled);
      setFailed(false);
    } catch (error) {
      console.error("Failed to load the blocked keys:", error);
      setFailed(true);
    }
  }, []);

  useEffect(() => {
    void load();
    const interval = setInterval(load, 10_000);
    return () => clearInterval(interval);
  }, [load]);

  const unblock = async (key: string) => {
    try {
      await rateLimiterApi.unblockKey(key);
      toast.success(`${key} unblocked`);
    } catch (error) {
      console.error("Failed to unblock the key:", error);
      toast.error(`${key} was not unblocked`);
    }
    void load();
  };

  const rows = (blocked ?? [])
    .filter(({ key }) => key.toLowerCase().includes(search.toLowerCase()))
    .sort((a, b) => b.blockedAt.localeCompare(a.blockedAt));

  return (
    <>
      <PageHeader
        title="Blocked"
        description="Keys that suddenly sent far more requests than usual. All their requests are refused until the block ends."
      />
      {!enabled && (
        <p className="rounded-2xl bg-card px-6 py-4">
          Automatic blocking is turned off. Set <code>sentinel.abuse-mitigation.enabled=true</code> on the server to use it.
        </p>
      )}
      <Section title="Blocked now" actions={<SearchInput label="Find a key" value={search} onChange={setSearch} />}>
        {failed && (
          <p role="alert" className="mb-4 text-sm">
            The blocked keys could not be loaded. Trying again every 10 seconds.
          </p>
        )}
        {!blocked ? (
          !failed && <p className="text-sm text-muted-foreground">Loading blocked keys</p>
        ) : rows.length === 0 ? (
          <p className="text-sm text-muted-foreground">
            {search ? `No blocked key contains “${search}”.` : "Nobody is blocked."}
          </p>
        ) : (
          <Table>
            <TableHeader>
              <TableRow>
                <TableHead>Key</TableHead>
                <TableHead className="hidden md:table-cell">Reason</TableHead>
                <TableHead className="hidden sm:table-cell">Since</TableHead>
                <TableHead>Until</TableHead>
                <TableHead>
                  <span className="sr-only">Actions</span>
                </TableHead>
              </TableRow>
            </TableHeader>
            <TableBody>
              {rows.map(({ key, reason, blockedAt, expiresAt }) => (
                <TableRow key={key}>
                  <TableCell className="font-medium wrap-anywhere">{key}</TableCell>
                  <TableCell className="hidden text-muted-foreground wrap-anywhere md:table-cell">{reason}</TableCell>
                  <TableCell className="hidden whitespace-nowrap sm:table-cell">{time(blockedAt)}</TableCell>
                  <TableCell className="whitespace-nowrap">{time(expiresAt)}</TableCell>
                  <TableCell className="py-1 text-right">
                    <Button variant="outline" size="sm" aria-label={`Unblock ${key}`} onClick={() => unblock(key)}>
                      Unblock
                    </Button>
                  </TableCell>
                </TableRow>
              ))}
            </TableBody>
          </Table>
        )}
      </Section>
    </>
  );
};

export default Blocked;
