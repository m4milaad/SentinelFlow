import { useFormContext } from "react-hook-form";
import * as z from "zod";
import { FormControl, FormDescription, FormField, FormItem, FormLabel, FormMessage } from "@/components/ui/form";
import { Checkbox } from "@/components/ui/checkbox";
import { Input } from "@/components/ui/input";
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from "@/components/ui/select";
import { algorithmName } from "@/lib/format";
import { windowOf, windowText } from "@/lib/limits";

const algorithms = ["TOKEN_BUCKET", "SLIDING_WINDOW", "FIXED_WINDOW", "LEAKY_BUCKET"] as const;

const wholeNumber = (max: number) =>
  z
    .number({ error: "Enter a number" })
    .int("Enter a whole number")
    .min(1, "Enter 1 or more")
    .max(max, `Enter ${max.toLocaleString()} or less`);

export const limitSchema = z.object({
  capacity: wholeNumber(1_000_000),
  refillRate: wholeNumber(1_000_000),
  algorithm: z.enum(algorithms, { error: "Choose an algorithm" }),
  windowSeconds: wholeNumber(31_622_400).optional(),
  testMode: z.boolean({ error: "Must be true or false" }).optional(),
});

interface NumberFieldProps {
  name: string;
  label: string;
  hint: string;
}

export const NumberField = ({ name, label, hint }: NumberFieldProps) => {
  const { control } = useFormContext();
  return (
    <FormField
      control={control}
      name={name}
      render={({ field }) => (
        <FormItem>
          <FormLabel>{label}</FormLabel>
          <FormControl>
            <Input
              type="number"
              min={1}
              {...field}
              value={Number.isNaN(field.value) ? "" : (field.value as number)}
              onChange={(e) => field.onChange(e.target.valueAsNumber)}
            />
          </FormControl>
          <FormDescription>{hint}</FormDescription>
          <FormMessage />
        </FormItem>
      )}
    />
  );
};

/** Must stand inside a <Form>. */
export const TestModeField = () => {
  const { control } = useFormContext();
  return (
    <FormField
      control={control}
      name="testMode"
      render={({ field }) => (
        <FormItem className="flex items-start gap-3 space-y-0">
          <FormControl>
            <Checkbox
              className="mt-0.5"
              checked={field.value === true}
              onCheckedChange={(checked) => field.onChange(checked === true)}
            />
          </FormControl>
          <div className="space-y-1">
            <FormLabel>Only test this limit</FormLabel>
            <FormDescription>Lets every request through and counts the ones it would have rejected</FormDescription>
          </div>
        </FormItem>
      )}
    />
  );
};

const windows = [1, 60, 3600, 86_400, 7 * 86_400, 30 * 86_400];

const WindowField = ({ seconds }: { seconds: number }) => {
  const { control } = useFormContext();
  return (
    <FormField
      control={control}
      name="windowSeconds"
      render={({ field }) => (
        <FormItem>
          <FormLabel>Window</FormLabel>
          <Select onValueChange={(value) => field.onChange(Number(value))} value={String(seconds)}>
            <FormControl>
              <SelectTrigger>
                <SelectValue />
              </SelectTrigger>
            </FormControl>
            <SelectContent>
              {[...new Set([...windows, seconds])]
                .sort((a, b) => a - b)
                .map((length) => (
                  <SelectItem key={length} value={String(length)}>
                    Per {windowText(length)}
                  </SelectItem>
                ))}
            </SelectContent>
          </Select>
          <FormDescription>The time in which the capacity can be used</FormDescription>
          <FormMessage />
        </FormItem>
      )}
    />
  );
};

/** Capacity, algorithm, and its refill rate or window. Must stand inside a <Form>. */
export const LimitFields = () => {
  const { control, watch } = useFormContext();
  const seconds = windowOf({ algorithm: watch("algorithm") as string, windowSeconds: watch("windowSeconds") as number | undefined });
  return (
    <>
      <NumberField name="capacity" label="Capacity" hint={seconds ? "Most requests in one window" : "Most requests let through at once"} />
      <FormField
        control={control}
        name="algorithm"
        render={({ field }) => (
          <FormItem>
            <FormLabel>Algorithm</FormLabel>
            <Select onValueChange={field.onChange} value={field.value as string}>
              <FormControl>
                <SelectTrigger>
                  <SelectValue placeholder="Choose an algorithm" />
                </SelectTrigger>
              </FormControl>
              <SelectContent>
                {algorithms.map((algorithm) => (
                  <SelectItem key={algorithm} value={algorithm}>
                    {algorithmName(algorithm)}
                  </SelectItem>
                ))}
              </SelectContent>
            </Select>
            <FormDescription>How requests are counted</FormDescription>
            <FormMessage />
          </FormItem>
        )}
      />
      {seconds ? (
        <WindowField seconds={seconds} />
      ) : (
        <NumberField name="refillRate" label="Refill per second" hint="How fast used capacity comes back" />
      )}
    </>
  );
};
