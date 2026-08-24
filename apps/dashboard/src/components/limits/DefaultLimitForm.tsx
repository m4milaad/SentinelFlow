import { useForm } from "react-hook-form";
import { zodResolver } from "@hookform/resolvers/zod";
import * as z from "zod";
import { Button } from "@/components/ui/button";
import { Form } from "@/components/ui/form";
import type { RateLimiterConfig } from "@/services/rateLimiterApi";
import { LimitFields, limitSchema, NumberField, TestModeField } from "./LimitFields";

const schema = limitSchema.extend({
  cleanupSeconds: z.number({ error: "Enter a number" }).int("Enter a whole number").min(1, "Enter 1 or more"),
});

export type DefaultLimit = z.infer<typeof schema>;

interface DefaultLimitFormProps {
  config: RateLimiterConfig;
  onSave: (limit: DefaultLimit) => Promise<boolean>;
}

export const DefaultLimitForm = ({ config, onSave }: DefaultLimitFormProps) => {
  const form = useForm<DefaultLimit>({
    resolver: zodResolver(schema),
    values: {
      capacity: config.capacity,
      refillRate: config.refillRate,
      algorithm: config.algorithm as DefaultLimit["algorithm"],
      testMode: config.testMode,
      windowSeconds: config.windowSeconds ?? undefined,
      cleanupSeconds: config.cleanupIntervalMs / 1000,
    },
    resetOptions: { keepDirtyValues: true },
  });

  return (
    <Form {...form}>
      <form onSubmit={form.handleSubmit(async (limit) => (await onSave(limit)) && form.reset(limit))}>
        <div className="grid gap-x-6 gap-y-5 sm:grid-cols-2 xl:grid-cols-4">
          <LimitFields />
          <NumberField name="cleanupSeconds" label="Clean up every" hint="Seconds between removing idle keys" />
        </div>
        <div className="mt-5">
          <TestModeField />
        </div>
        <Button type="submit" className="mt-5" disabled={!form.formState.isDirty || form.formState.isSubmitting}>
          Save default limit
        </Button>
      </form>
    </Form>
  );
};
