import { useState, type ReactNode } from "react";
import { Menu } from "lucide-react";
import { Button } from "@/components/ui/button";
import { Sheet, SheetContent, SheetDescription, SheetTitle, SheetTrigger } from "@/components/ui/sheet";
import { useLocation } from "@/lib/router";
import { cn } from "@/lib/utils";
import { Brand } from "./Brand";
import { CommandMenu } from "./CommandMenu";
import { Sidebar } from "./Sidebar";

export const DashboardLayout = ({ children }: { children: ReactNode }) => {
  const [menuOpen, setMenuOpen] = useState(false);
  const [searchOpen, setSearchOpen] = useState(false);
  const [collapsed, setCollapsed] = useState(false);
  const { pathname } = useLocation();

  return (
    <div className="flex h-dvh w-full flex-col overflow-hidden lg:flex-row">
      <aside className={cn("hidden shrink-0 lg:block", collapsed ? "w-20" : "w-[17rem]")}>
        <Sidebar
          collapsed={collapsed}
          onToggle={() => setCollapsed(!collapsed)}
          onSearch={() => setSearchOpen(true)}
        />
      </aside>

      <div className="flex items-center justify-between px-4 py-2 lg:hidden">
        <Brand />
        <Sheet open={menuOpen} onOpenChange={setMenuOpen}>
          <SheetTrigger asChild>
            <Button variant="ghost" size="icon" aria-label="Open menu">
              <Menu aria-hidden="true" />
            </Button>
          </SheetTrigger>
          <SheetContent side="left" className="w-72 bg-background p-0">
            <SheetTitle className="sr-only">Menu</SheetTitle>
            <SheetDescription className="sr-only">Pages, server status and account</SheetDescription>
            <Sidebar
              onNavigate={() => setMenuOpen(false)}
              onSearch={() => {
                setMenuOpen(false);
                setSearchOpen(true);
              }}
            />
          </SheetContent>
        </Sheet>
      </div>

      {/* The key starts every page at the top instead of at the previous page's scroll position */}
      <main key={pathname} className="min-h-0 flex-1 overflow-y-auto bg-panel lg:my-2 lg:mr-2 lg:rounded-2xl">
        <div className="mx-auto max-w-[90rem] space-y-4 p-4 sm:p-6">{children}</div>
      </main>
      <CommandMenu open={searchOpen} onOpenChange={setSearchOpen} />
    </div>
  );
};
