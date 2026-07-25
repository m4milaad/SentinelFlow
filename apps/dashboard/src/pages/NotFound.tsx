import { Link, useLocation } from "@/lib/router";
import { useEffect } from "react";

const NotFound = () => {
  const location = useLocation();

  useEffect(() => {
    console.error("404 Error: User attempted to access non-existent route:", location.pathname);
  }, [location.pathname]);

  return (
    <main className="grid min-h-dvh place-items-center p-6">
      <div>
        <h1 className="text-2xl font-semibold tracking-tight">This page does not exist</h1>
        <p className="mb-5 mt-1.5 text-muted-foreground">Check the address, or start from the dashboard.</p>
        <Link to="/" className="font-medium underline underline-offset-4">
          Go to the dashboard
        </Link>
      </div>
    </main>
  );
};

export default NotFound;
