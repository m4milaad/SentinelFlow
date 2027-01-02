import { lazy, Suspense, useSyncExternalStore } from "react";
import { Toaster as Sonner } from "@/components/ui/sonner";
import { TooltipProvider } from "@/components/ui/tooltip";
import { ThemeProvider } from "next-themes";
import { useLocation } from "@/lib/router";
import { AppProvider } from "./contexts/AppContext";
import { ErrorBoundary } from "./components/ErrorBoundary";
import { DashboardLayout } from "./components/layout/DashboardLayout";
import { getToken, onTokenChange } from "./services/rateLimiterApi";
import Login from "./pages/Login";
const Dashboard = lazy(() => import("./pages/Dashboard"));
const Algorithms = lazy(() => import("./pages/Algorithms"));
const Configuration = lazy(() => import("./pages/Configuration"));
const Scheduling = lazy(() => import("./pages/Scheduling"));
const LoadTesting = lazy(() => import("./pages/LoadTesting"));
const Analytics = lazy(() => import("./pages/Analytics"));
const ApiKeys = lazy(() => import("./pages/ApiKeys"));
const Adaptive = lazy(() => import("./pages/Adaptive"));
const Changes = lazy(() => import("./pages/Changes"));
const Blocked = lazy(() => import("./pages/Blocked"));
const Alerts = lazy(() => import("./pages/Alerts"));
const NotFound = lazy(() => import("./pages/NotFound"));

const routes = {
  "/": Dashboard,
  "/algorithms": Algorithms,
  "/configuration": Configuration,
  "/scheduling": Scheduling,
  "/load-testing": LoadTesting,
  "/analytics": Analytics,
  "/api-keys": ApiKeys,
  "/adaptive": Adaptive,
  "/changes": Changes,
  "/blocked": Blocked,
  "/alerts": Alerts,
} as const;

const AppRoute = () => {
  const { pathname } = useLocation();
  const Page = routes[pathname as keyof typeof routes];

  return (
    <Suspense fallback={<div className="min-h-screen bg-background" aria-label="Loading page" />}>
      {Page ? (
        <DashboardLayout>
          <Suspense fallback={<p role="status" className="px-1 text-muted-foreground">Loading</p>}>
            <Page />
          </Suspense>
        </DashboardLayout>
      ) : (
        <NotFound />
      )}
    </Suspense>
  );
};

const LoggedInApp = () => {
  const token = useSyncExternalStore(onTokenChange, getToken);

  if (!token) {
    return <Login />;
  }
  return (
    <AppProvider>
      <TooltipProvider>
        <Sonner />
        <AppRoute />
      </TooltipProvider>
    </AppProvider>
  );
};

const App = () => (
  <ErrorBoundary>
    {/* React 19 warns about the theme script, which never runs in a client-rendered app */}
    <ThemeProvider attribute="class" defaultTheme="dark" enableSystem scriptProps={{ type: "application/json" }}>
      <LoggedInApp />
    </ThemeProvider>
  </ErrorBoundary>
);

export default App;
