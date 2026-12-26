import { cn } from "@/lib/utils";

/** The logo: the O of FLOW is the mark, so the collapsed sidebar shows only that. */
export const Brand = ({ iconOnly = false, className }: { iconOnly?: boolean; className?: string }) => (
  <span className={cn("block shrink-0", iconOnly ? "w-8" : "w-44", className)}>
    {iconOnly ? (
      <svg viewBox="0 0 100 100" aria-hidden="true">
        <path fill="#1B36E0" d="M0 0H100V100H0Z" />
        <path fill="#F4F1FF" d="M50 12V88L12 50Z" />
        <path fill="#FF4F1F" d="M50 12L88 50L50 88Z" />
      </svg>
    ) : (
      <svg viewBox="0 0 1213 100" aria-hidden="true">
        <path
          className="fill-[#1B36E0] dark:fill-[#F4F1FF]"
          fillRule="evenodd"
          d="M0 0L100 0L100 100L0 100ZM36 26L100 26L100 40L36 40ZM0 60L64 60L64 74L0 74ZM107 0L207 0L207 100L107 100ZM143 26L207 26L207 40L143 40ZM143 60L207 60L207 74L143 74ZM214 0L314 0L314 100L214 100ZM252 0L280 0L280 56ZM276 100L248 100L248 44ZM321 0L421 0L421 38L389 38L389 100L353 100L353 38L321 38ZM428 0L464 0L464 100L428 100ZM471 0L571 0L571 100L471 100ZM509 0L537 0L537 56ZM533 100L505 100L505 44ZM578 0L678 0L678 100L578 100ZM614 26L678 26L678 40L614 40ZM614 60L678 60L678 74L614 74ZM685 0L721 0L721 62L769 62L769 100L685 100ZM776 0L868 0L868 26L812 26L812 40L868 40L868 66L812 66L812 100L776 100ZM875 0L911 0L911 62L959 62L959 100L875 100ZM966 0L1066 0L1066 100L966 100ZM1073 0L1213 0L1213 100L1073 100ZM1105 0L1129 0L1117 62ZM1157 0L1181 0L1169 62ZM1131 100L1155 100L1143 38Z"
        />
        <path className="fill-[#F4F1FF] dark:fill-[#1B36E0]" d="M1016 12L1016 88L978 50Z" />
        <path fill="#FF4F1F" d="M1016 12L1054 50L1016 88Z" />
      </svg>
    )}
    <span className="sr-only">SentinelFlow</span>
  </span>
);
