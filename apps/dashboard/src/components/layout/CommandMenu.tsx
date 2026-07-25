import { useEffect } from "react";
import {
  CommandDialog,
  CommandEmpty,
  CommandGroup,
  CommandInput,
  CommandItem,
  CommandList,
} from "@/components/ui/command";
import { DialogDescription, DialogTitle } from "@/components/ui/dialog";
import { navigate } from "@/lib/router";
import { navGroups } from "./navigation";

interface CommandMenuProps {
  open: boolean;
  onOpenChange: (open: boolean) => void;
}

export const CommandMenu = ({ open, onOpenChange }: CommandMenuProps) => {
  useEffect(() => {
    const onKeyDown = (event: KeyboardEvent) => {
      if (event.key.toLowerCase() === "k" && (event.ctrlKey || event.metaKey)) {
        event.preventDefault();
        onOpenChange(!open);
      }
    };
    window.addEventListener("keydown", onKeyDown);
    return () => window.removeEventListener("keydown", onKeyDown);
  }, [open, onOpenChange]);

  return (
    <CommandDialog open={open} onOpenChange={onOpenChange}>
      <DialogTitle className="sr-only">Go to a page</DialogTitle>
      <DialogDescription className="sr-only">Type the name of a page</DialogDescription>
      <CommandInput placeholder="Go to a page" />
      <CommandList>
        <CommandEmpty>No page with that name.</CommandEmpty>
        {navGroups.map((group) => (
          <CommandGroup key={group.title} heading={group.title}>
            {group.items.map((item) => (
              <CommandItem
                key={item.url}
                keywords={item.keywords}
                onSelect={() => {
                  onOpenChange(false);
                  navigate(item.url);
                }}
              >
                <item.icon className="mr-2 h-4 w-4" aria-hidden="true" />
                {item.title}
              </CommandItem>
            ))}
          </CommandGroup>
        ))}
      </CommandList>
    </CommandDialog>
  );
};
