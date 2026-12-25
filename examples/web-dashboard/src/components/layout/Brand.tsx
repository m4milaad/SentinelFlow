import { cn } from "@/lib/utils";

const half =
  "M304 16H106C51 16 1 55 1 106S45 189 96 189H190L99 154C54 137 57 85 106 85H213Q234 85 248 71Z";

const Wordmark = () => (
  <svg viewBox="0 0 878 109" className="h-[1.05rem] shrink-0 fill-foreground" fillRule="evenodd" aria-hidden="true">
    <path transform="translate(0 0)" d="M81 35H58C57 27 51 22 41 22C32 22 27 26 27 32C27 40 36 43 49 46C69 51 83 58 83 77C83 97 66 109 42 109C18 109 2 97 0 76H23C25 85 32 91 43 91C53 91 60 87 60 80C60 72 51 69 36 65C17 60 4 54 4 35C4 16 20 4 42 4C65 4 80 16 81 35Z" />
    <path transform="translate(88 0)" d="M80 74H22C23 85 30 91 41 91Q52 91 57 83H79C74 99 60 109 41 109C16 109 0 93 0 69S17 28 41 28C65 28 83 45 80 74ZM22 60H59C57 50 51 45 41 45S25 50 22 60Z" />
    <path transform="translate(177 0)" d="M0 106V30H22V40Q30 28 47 28C65 28 77 40 77 60V106H55V64C55 53 49 47 39 47S22 54 22 65V106Z" />
    <path transform="translate(257 0)" d="M12 10H34V30H52V47H34V80Q34 90 44 90L52 89V106Q45 108 37 108Q12 108 12 83V47H0V30H12Z" />
    <path transform="translate(316 0)" d="M2 30H24V106H2ZM0 12A13 12 0 1 0 26 12A13 12 0 1 0 0 12Z" />
    <path transform="translate(353 0)" d="M0 106V30H22V40Q30 28 47 28C65 28 77 40 77 60V106H55V64C55 53 49 47 39 47S22 54 22 65V106Z" />
    <path transform="translate(438 0)" d="M80 74H22C23 85 30 91 41 91Q52 91 57 83H79C74 99 60 109 41 109C16 109 0 93 0 69S17 28 41 28C65 28 83 45 80 74ZM22 60H59C57 50 51 45 41 45S25 50 22 60Z" />
    <path transform="translate(528 0)" d="M0 5H22V106H0Z" />
    <path transform="translate(563 0)" d="M0 5H68V24H23V49H63V68H23V106H0Z" />
    <path transform="translate(641 0)" d="M0 5H22V106H0Z" />
    <path transform="translate(671 0)" d="M0 68.5A42 40.5 0 1 0 84 68.5A42 40.5 0 1 0 0 68.5ZM22 68.5A20 22 0 1 0 62 68.5A20 22 0 1 0 22 68.5Z" />
    <path transform="translate(754 0)" d="M0 30H23L37 79L52 30H72L88 79L102 30H124L99 106H77L62 60L47 106H25Z" />
  </svg>
);

/** The logo. Its white parts turn dark in light mode. */
export const Brand = ({ iconOnly = false, className }: { iconOnly?: boolean; className?: string }) => (
  <span className={cn("flex items-center gap-2.5", className)}>
    <svg viewBox="0 0 304 304" className="h-7 w-7 shrink-0" aria-hidden="true">
      <path className="fill-foreground" d={half} />
      <path fill="#00DFAB" transform="rotate(180 152 152)" d={half} />
    </svg>
    {!iconOnly && <Wordmark />}
    <span className="sr-only">SentinelFlow</span>
  </span>
);
