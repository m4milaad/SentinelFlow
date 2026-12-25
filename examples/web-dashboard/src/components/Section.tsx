import { useId, type ReactNode } from "react";
import { cn } from "@/lib/utils";

interface SectionProps {
  title: string;
  description?: string;
  actions?: ReactNode;
  children: ReactNode;
  className?: string;
}

export const Section = ({ title, description, actions, children, className }: SectionProps) => {
  const id = useId();
  return (
    <section aria-labelledby={id} className={cn("min-w-0 rounded-2xl bg-card p-5 sm:p-6", className)}>
      <div className="mb-4 flex flex-wrap items-end justify-between gap-x-6 gap-y-3">
        <div>
          <h2 id={id} className="font-medium">
            {title}
          </h2>
          {description && <p className="mt-0.5 max-w-[70ch] text-sm text-muted-foreground">{description}</p>}
        </div>
        {actions && <div className="flex flex-wrap items-center gap-2">{actions}</div>}
      </div>
      {children}
    </section>
  );
};
