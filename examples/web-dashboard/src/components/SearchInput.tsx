import { Search } from "lucide-react";
import { Input } from "@/components/ui/input";

interface SearchInputProps {
  label: string;
  value: string;
  onChange: (value: string) => void;
}

export const SearchInput = ({ label, value, onChange }: SearchInputProps) => (
  <div className="relative w-full sm:w-64">
    <Search
      className="absolute left-3 top-1/2 h-4 w-4 -translate-y-1/2 text-muted-foreground"
      aria-hidden="true"
    />
    <Input
      type="search"
      aria-label={label}
      placeholder={label}
      value={value}
      onChange={(e) => onChange(e.target.value)}
      className="pl-9"
    />
  </div>
);
