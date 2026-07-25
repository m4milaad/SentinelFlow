# Components from shadcn/ui

Every `.tsx` file in this folder started as a component of [shadcn/ui](https://ui.shadcn.com) (MIT, see [THIRD-PARTY-NOTICES](../../../../../THIRD-PARTY-NOTICES)). None of them is a component of our own, which live in `components` above.

| Files | Built on |
|---|---|
| `alert-dialog`, `checkbox`, `dialog`, `dropdown-menu`, `label`, `progress`, `select`, `slider`, `tabs`, `toggle`, `toggle-group`, `tooltip` | [Radix](https://www.radix-ui.com/primitives) |
| `sheet` | Radix Dialog |
| `badge`, `button` | Radix Slot (`button` only) and `class-variance-authority` |
| `command` | [cmdk](https://github.com/pacocoursey/cmdk) |
| `form` | [react-hook-form](https://react-hook-form.com) |
| `sonner` | [sonner](https://github.com/emilkowalski/sonner) |
| `card`, `input`, `table`, `textarea` | Plain HTML elements |

They are kept close to upstream on purpose: do not rewrite or reformat them, so that fixes from upstream can be taken over. Some classes differ, to match the colors and corners of this dashboard. `npx shadcn@latest add <name>` fetches a current version (settings in [components.json](../../../components.json)); compare before you overwrite.
