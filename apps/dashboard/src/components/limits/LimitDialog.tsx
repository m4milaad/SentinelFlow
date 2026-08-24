import { useForm } from "react-hook-form";
import { zodResolver } from "@hookform/resolvers/zod";
import * as z from "zod";
import { Button } from "@/components/ui/button";
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from "@/components/ui/dialog";
import { Form, FormControl, FormDescription, FormField, FormItem, FormLabel, FormMessage } from "@/components/ui/form";
import { Input } from "@/components/ui/input";
import type { Limit } from "@/lib/limits";
import { LimitFields, limitSchema, TestModeField } from "./LimitFields";

export type LimitKind = "key" | "pattern";

const texts = {
  key: { label: "Key", placeholder: "user:4821", hint: "Must match the key in the request exactly" },
  pattern: { label: "Pattern", placeholder: "user:*", hint: "* stands for any text: user:* covers user:4821 and user:977" },
};

const schemas = {
  key: limitSchema.extend({ name: z.string().trim().min(1, "Enter a key").max(255) }),
  pattern: limitSchema.extend({
    name: z.string().trim().min(1, "Enter a pattern").max(255).includes("*", "Add a * or set a limit for a single key"),
  }),
};

interface LimitDialogProps {
  kind: LimitKind;
  /** The name to start with. Fixed when lockName is set. */
  name?: string;
  lockName?: boolean;
  limit?: Limit;
  onClose: () => void;
  /** Resolves to true once saved */
  onSave: (name: string, limit: Limit) => Promise<boolean>;
}

/** Render it only while open, so each opening starts with fresh values. */
export const LimitDialog = ({ kind, name = "", lockName, limit, onClose, onSave }: LimitDialogProps) => {
  const text = texts[kind];
  const form = useForm<z.infer<typeof schemas.key>>({
    resolver: zodResolver(schemas[kind]),
    defaultValues: {
      name,
      capacity: limit?.capacity ?? 10,
      refillRate: limit?.refillRate ?? 5,
      algorithm: (limit?.algorithm ?? "TOKEN_BUCKET") as z.infer<typeof limitSchema>["algorithm"],
      testMode: limit?.testMode,
      windowSeconds: limit?.windowSeconds ?? undefined,
    },
  });

  const submit = form.handleSubmit(async ({ name: newName, ...newLimit }) => {
    if (await onSave(newName, newLimit)) onClose();
  });

  return (
    <Dialog open onOpenChange={(open) => !open && onClose()}>
      <DialogContent>
        <DialogHeader>
          <DialogTitle>{name ? `Limit for ${name}` : `Add a limit for a ${kind}`}</DialogTitle>
          <DialogDescription>Applies to the next request.</DialogDescription>
        </DialogHeader>
        <Form {...form}>
          <form onSubmit={submit} className="space-y-5">
            {!lockName && (
              <FormField
                control={form.control}
                name="name"
                render={({ field }) => (
                  <FormItem>
                    <FormLabel>{text.label}</FormLabel>
                    <FormControl>
                      <Input placeholder={text.placeholder} autoComplete="off" {...field} />
                    </FormControl>
                    <FormDescription>{text.hint}</FormDescription>
                    <FormMessage />
                  </FormItem>
                )}
              />
            )}
            <LimitFields />
            <TestModeField />
            <DialogFooter>
              <Button type="button" variant="outline" onClick={onClose}>
                Cancel
              </Button>
              <Button type="submit" disabled={form.formState.isSubmitting}>
                Save limit
              </Button>
            </DialogFooter>
          </form>
        </Form>
      </DialogContent>
    </Dialog>
  );
};
