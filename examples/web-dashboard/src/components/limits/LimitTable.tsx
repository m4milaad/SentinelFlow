import { useState } from "react";
import { Pencil, Plus, Trash2 } from "lucide-react";
import { SearchInput } from "@/components/SearchInput";
import { Section } from "@/components/Section";
import {
  AlertDialog,
  AlertDialogAction,
  AlertDialogCancel,
  AlertDialogContent,
  AlertDialogDescription,
  AlertDialogFooter,
  AlertDialogHeader,
  AlertDialogTitle,
} from "@/components/ui/alert-dialog";
import { Button } from "@/components/ui/button";
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table";
import { algorithmName } from "@/lib/format";
import type { Limit } from "@/lib/limits";
import { LimitDialog, type LimitKind } from "./LimitDialog";

interface LimitTableProps {
  kind: LimitKind;
  title: string;
  description: string;
  empty: string;
  limits: Record<string, Partial<Limit>>;
  defaults: Limit;
  onSave: (name: string, limit: Limit, previousName?: string) => Promise<boolean>;
  onDelete: (name: string) => Promise<void>;
}

export const LimitTable = ({
  kind,
  title,
  description,
  empty,
  limits,
  defaults,
  onSave,
  onDelete,
}: LimitTableProps) => {
  const [search, setSearch] = useState("");
  // "" means a new limit
  const [editing, setEditing] = useState<string | null>(null);
  const [deleting, setDeleting] = useState<string | null>(null);

  const all = Object.entries(limits).sort(([a], [b]) => a.localeCompare(b));
  const rows = all.filter(([name]) => name.toLowerCase().includes(search.toLowerCase()));

  return (
    <Section
      title={title}
      description={description}
      actions={
        <>
          {all.length > 5 && <SearchInput label={`Find a ${kind}`} value={search} onChange={setSearch} />}
          <Button variant="outline" onClick={() => setEditing("")}>
            <Plus aria-hidden="true" />
            Add a {kind}
          </Button>
        </>
      }
    >
      {rows.length === 0 ? (
        <p className="text-sm text-muted-foreground">{search ? `No ${kind} contains “${search}”.` : empty}</p>
      ) : (
        <Table>
          <TableHeader>
            <TableRow>
              <TableHead className="w-2/5">{kind === "key" ? "Key" : "Pattern"}</TableHead>
              <TableHead className="text-right">Capacity</TableHead>
              <TableHead className="text-right">Per second</TableHead>
              <TableHead className="hidden sm:table-cell">Algorithm</TableHead>
              <TableHead>
                <span className="sr-only">Actions</span>
              </TableHead>
            </TableRow>
          </TableHeader>
          <TableBody>
            {rows.map(([name, limit]) => (
              <TableRow key={name}>
                <TableCell className="break-all font-medium">
                  {name}
                  {limit.testMode && <span className="block text-sm font-normal text-caution">Only tested, rejects nothing</span>}
                </TableCell>
                <TableCell className="text-right">{(limit.capacity || defaults.capacity).toLocaleString()}</TableCell>
                <TableCell className="text-right">
                  {(limit.refillRate || defaults.refillRate).toLocaleString()}
                </TableCell>
                <TableCell className="hidden sm:table-cell">
                  {algorithmName(limit.algorithm || defaults.algorithm)}
                </TableCell>
                <TableCell className="whitespace-nowrap py-1 text-right">
                  <Button variant="ghost" size="icon" aria-label={`Edit ${name}`} onClick={() => setEditing(name)}>
                    <Pencil aria-hidden="true" />
                  </Button>
                  <Button variant="ghost" size="icon" aria-label={`Delete ${name}`} onClick={() => setDeleting(name)}>
                    <Trash2 aria-hidden="true" />
                  </Button>
                </TableCell>
              </TableRow>
            ))}
          </TableBody>
        </Table>
      )}

      {editing !== null && (
        <LimitDialog
          kind={kind}
          name={editing}
          limit={editing ? { ...defaults, ...limits[editing] } : defaults}
          onClose={() => setEditing(null)}
          onSave={(name, limit) => onSave(name, limit, editing || undefined)}
        />
      )}

      <AlertDialog open={deleting !== null} onOpenChange={(open) => !open && setDeleting(null)}>
        <AlertDialogContent>
          <AlertDialogHeader>
            <AlertDialogTitle>Delete the limit for {deleting}?</AlertDialogTitle>
            <AlertDialogDescription>
              {kind === "key"
                ? "The key then uses the longest matching pattern, or the default limit."
                : "Its keys then use another matching pattern, or the default limit."}
            </AlertDialogDescription>
          </AlertDialogHeader>
          <AlertDialogFooter>
            <AlertDialogCancel>Cancel</AlertDialogCancel>
            <AlertDialogAction
              className="bg-destructive text-destructive-foreground hover:bg-destructive/90"
              onClick={() => deleting && onDelete(deleting)}
            >
              Delete limit
            </AlertDialogAction>
          </AlertDialogFooter>
        </AlertDialogContent>
      </AlertDialog>
    </Section>
  );
};
