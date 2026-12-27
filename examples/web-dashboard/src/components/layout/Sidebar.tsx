import { useRef } from "react";
import { LogOut, Moon, PanelLeft, Search, Sun } from "lucide-react";
import { useTheme } from "next-themes";
import { useApp } from "@/contexts/AppContext";
import { canAnimate, gsap, useGSAP } from "@/lib/motion";
import { NavLink, useLocation } from "@/lib/router";
import { cn } from "@/lib/utils";
import { rateLimiterApi } from "@/services/rateLimiterApi";
import { Brand } from "./Brand";
import { navGroups } from "./navigation";

const rowClass =
  "flex w-full items-center gap-3 rounded-xl px-3 py-2.5 text-[0.9375rem] outline-none transition-colors focus-visible:ring-2 focus-visible:ring-ring";
const quietClass = "text-muted-foreground hover:bg-accent/60 hover:text-foreground";

const ServerStatus = ({ collapsed }: { collapsed: boolean }) => {
  const { isConnected, realtimeMetrics } = useApp();
  const [dot, title, detail] = !isConnected
    ? ["bg-denied", "Server not connected", "Trying again every 5 seconds"]
    : realtimeMetrics?.redisConnected
      ? ["bg-up", "Server connected", "Limits shared through Redis"]
      : ["bg-caution", "Connected, no Redis", "Each instance counts on its own"];

  return (
    <div
      className={cn("flex gap-3 rounded-2xl text-sm", collapsed ? "justify-center py-3" : "bg-card p-4")}
      role="status"
      title={collapsed ? title : undefined}
    >
      <span className={cn("mt-1.5 h-2 w-2 shrink-0 rounded-full", dot)} aria-hidden="true" />
      <span className={cn(collapsed && "sr-only")}>
        <span className="block">{title}</span>
        <span className="mt-0.5 block text-muted-foreground">{detail}</span>
      </span>
    </div>
  );
};

interface SidebarProps {
  onSearch: () => void;
  onNavigate?: () => void;
  collapsed?: boolean;
  onToggle?: () => void;
}

export const Sidebar = ({ onSearch, onNavigate, collapsed = false, onToggle }: SidebarProps) => {
  const { resolvedTheme, setTheme } = useTheme();
  const { pathname } = useLocation();
  const nav = useRef<HTMLElement>(null);
  const marker = useRef<HTMLSpanElement>(null);

  // The marker of the current page glides to the next one
  useGSAP(
    () => {
      const current = nav.current?.querySelector("[aria-current=page]");
      if (!nav.current || !current) return;
      const { top, height } = current.getBoundingClientRect();
      const isPlaced = Number(gsap.getProperty(marker.current, "opacity")) > 0;
      gsap.to(marker.current, {
        y: top - nav.current.getBoundingClientRect().top,
        height,
        opacity: 1,
        duration: isPlaced && canAnimate() ? 0.35 : 0,
        ease: "power3.out",
        overwrite: true,
      });
    },
    { dependencies: [pathname, collapsed] },
  );

  const isDark = resolvedTheme === "dark";
  const ThemeIcon = isDark ? Sun : Moon;
  const themeLabel = isDark ? "Light mode" : "Dark mode";
  const labelClass = collapsed ? "sr-only" : "truncate";

  return (
    <div className="flex h-full flex-col gap-5 overflow-y-auto p-4">
      <div className={cn("flex items-center py-1", collapsed ? "flex-col gap-4" : "justify-between pl-2")}>
        <Brand iconOnly={collapsed} />
        {onToggle && (
          <button
            type="button"
            onClick={onToggle}
            aria-label={collapsed ? "Expand sidebar" : "Collapse sidebar"}
            className={cn("rounded-lg p-2 outline-none focus-visible:ring-2 focus-visible:ring-ring", quietClass)}
          >
            <PanelLeft className="h-[1.125rem] w-[1.125rem]" aria-hidden="true" />
          </button>
        )}
      </div>

      <button
        type="button"
        onClick={onSearch}
        title={collapsed ? "Search" : undefined}
        className={cn(rowClass, "bg-card text-muted-foreground hover:text-foreground")}
      >
        <Search className="h-[1.125rem] w-[1.125rem] shrink-0" aria-hidden="true" />
        <span className={cn(labelClass, "flex-1 text-left")}>Search</span>
        {!collapsed && <kbd className="rounded-md bg-muted px-1.5 py-0.5 font-sans text-xs">Ctrl K</kbd>}
      </button>

      <nav ref={nav} className="relative flex-1" aria-label="Main">
        <span ref={marker} className="absolute inset-x-0 top-0 rounded-xl bg-accent opacity-0" aria-hidden="true" />
        <div className="relative space-y-5">
          {navGroups.map((group) => (
            <div key={group.title}>
              <h2 className={cn("mb-1.5 px-3 text-sm text-muted-foreground", collapsed && "sr-only")}>{group.title}</h2>
              <ul className="space-y-0.5">
                {group.items.map((item) => (
                  <li key={item.url}>
                    <NavLink
                      to={item.url}
                      end={item.url === "/"}
                      onClick={onNavigate}
                      title={collapsed ? item.title : undefined}
                      className={({ isActive }) => cn(rowClass, isActive ? "text-foreground" : quietClass)}
                    >
                      <item.icon className="h-[1.125rem] w-[1.125rem] shrink-0" aria-hidden="true" />
                      <span className={labelClass}>{item.title}</span>
                    </NavLink>
                  </li>
                ))}
              </ul>
            </div>
          ))}
        </div>
      </nav>

      <ServerStatus collapsed={collapsed} />

      <div>
        <button
          type="button"
          onClick={() => setTheme(isDark ? "light" : "dark")}
          title={collapsed ? themeLabel : undefined}
          className={cn(rowClass, quietClass)}
        >
          <ThemeIcon className="h-[1.125rem] w-[1.125rem] shrink-0" aria-hidden="true" />
          <span className={labelClass}>{themeLabel}</span>
        </button>
        <button
          type="button"
          onClick={() => rateLimiterApi.logout()}
          title={collapsed ? "Log out" : undefined}
          className={cn(rowClass, quietClass)}
        >
          <LogOut className="h-[1.125rem] w-[1.125rem] shrink-0" aria-hidden="true" />
          <span className={labelClass}>Log out</span>
        </button>
      </div>
    </div>
  );
};
