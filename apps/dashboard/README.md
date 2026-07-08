# Dashboard

The web interface of SentinelFlow. The released server has it inside, so you need this folder only to change it. What each page is for is in the [main README](../../README.md#dashboard).

![The first page](public/screenshots/dashboard-preview.png)

## Work on it

Start a server on `localhost:8080`, see [CONTRIBUTING.md](../../CONTRIBUTING.md#set-up). Then, with Node.js 22.13 or later:

```bash
npm ci
npm run dev
```

`localhost:5173` shows your changes at once and passes calls to the server on. Sign in with the account of that server.

| Command | |
|---|---|
| `npm run typecheck`, `npm run lint` | Must pass without warnings. `npm run lint:fix` repairs some |
| `npm run test:watch` | Tests while you work |
| `npm run test:coverage` | Tests with the coverage limits |
| `npm run build` | Writes the files that go into the server |

## Where things are

| In `src` | |
|---|---|
| `pages` | One file per page, loaded when it is opened |
| `services/rateLimiterApi.ts` | Every call to the server, and the sign-in |
| `components/ui` | Buttons, dialogs and the like, from [shadcn/ui](https://ui.shadcn.com), see [its notes](src/components/ui/README.md) |
| `components` | The rest, in folders by page |
| `components/layout/navigation.ts` | The menu. A new page goes in here and in `App.tsx` |
| `lib/motion.ts` | Animations with GSAP. They are off for people who asked their system for less motion |
| `index.css` | Colors for light and dark |

## Good to know

- The token is in the session storage: it is gone when the tab is closed.
- The first page asks `/metrics` every 5 seconds and keeps the last 5 minutes itself. Analytics come from the server, which has 70 days.
- The Algorithms page simulates in the browser and does not ask the server. `utils/algorithmSimulator.ts` follows the limit classes of the server: change both together.
- `Ctrl K` opens the search. Alt with D, A, C, L or K opens Dashboard, Algorithms, Configuration, Load testing or Keys.
