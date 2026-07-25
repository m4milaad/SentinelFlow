import {
  Activity,
  Ban,
  BarChart3,
  Bell,
  CalendarClock,
  FlaskConical,
  Gauge,
  History,
  KeyRound,
  LayoutGrid,
  SlidersHorizontal,
  type LucideIcon,
} from "lucide-react";

interface NavItem {
  title: string;
  url: string;
  icon: LucideIcon;
  /** Other words to find the page by */
  keywords: string[];
}

export const navGroups: { title: string; items: NavItem[] }[] = [
  {
    title: "Platform",
    items: [
      { title: "Dashboard", url: "/", icon: LayoutGrid, keywords: ["home", "traffic"] },
      { title: "Keys", url: "/api-keys", icon: KeyRound, keywords: ["api keys", "users"] },
      { title: "Analytics", url: "/analytics", icon: BarChart3, keywords: ["reports"] },
      { title: "Alerts", url: "/alerts", icon: Bell, keywords: ["slack", "discord", "webhook", "notify"] },
      { title: "Blocked", url: "/blocked", icon: Ban, keywords: ["unblock", "abuse", "callers"] },
      { title: "Changes", url: "/changes", icon: History, keywords: ["audit", "history", "who"] },
    ],
  },
  {
    title: "Limits",
    items: [
      { title: "Configuration", url: "/configuration", icon: SlidersHorizontal, keywords: ["patterns", "default"] },
      { title: "Scheduling", url: "/scheduling", icon: CalendarClock, keywords: ["emergency", "cron"] },
      { title: "Adaptive", url: "/adaptive", icon: Activity, keywords: ["override", "automatic"] },
    ],
  },
  {
    title: "Try out",
    items: [
      { title: "Algorithms", url: "/algorithms", icon: FlaskConical, keywords: ["simulation", "compare"] },
      { title: "Load testing", url: "/load-testing", icon: Gauge, keywords: ["benchmark"] },
    ],
  },
];
