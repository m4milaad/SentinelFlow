import { FormEvent, useState } from "react";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { Brand } from "@/components/layout/Brand";
import { rateLimiterApi } from "@/services/rateLimiterApi";

// Decoration: demand over time against a fixed limit
const demand = [22, 30, 26, 38, 44, 36, 52, 60, 48, 66, 74, 92, 118, 104, 88, 70, 76, 58, 46, 54, 40, 34, 28, 36];
const LIMIT = 72;

const LimitLine = () => (
  <div className="m-2 ml-0 hidden overflow-hidden rounded-2xl bg-card lg:block" aria-hidden="true">
    <svg viewBox="0 0 480 300" preserveAspectRatio="none" className="h-full w-full">
      {demand.map((value, i) => {
        const passed = Math.min(value, LIMIT) * 2.2;
        const rejected = Math.max(0, value - LIMIT) * 2.2;
        return (
          <g key={i}>
            <rect className="fill-allowed" x={i * 20 + 3} width={14} y={186 - passed} height={passed} />
            <rect className="fill-denied" x={i * 20 + 3} width={14} y={190} height={rejected} />
          </g>
        );
      })}
      <rect className="fill-muted-foreground" x={0} y={187} width={480} height={2} />
    </svg>
  </div>
);

const Login = () => {
  const [error, setError] = useState("");
  const [isSubmitting, setIsSubmitting] = useState(false);

  const handleSubmit = async (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    const form = new FormData(event.currentTarget);
    setError("");
    setIsSubmitting(true);
    try {
      await rateLimiterApi.login(form.get("username") as string, form.get("password") as string);
    } catch (err) {
      setError(err instanceof Error ? err.message : "Login failed");
      setIsSubmitting(false);
    }
  };

  return (
    <main className="grid min-h-dvh lg:grid-cols-[minmax(26rem,2fr)_3fr]">
      <div className="flex flex-col justify-between gap-12 p-6 sm:p-12">
        <Brand className="w-64" />
        <div className="w-full max-w-sm">
          <h1 className="text-2xl font-semibold tracking-tight">Sign in</h1>
          <p className="mb-8 mt-1.5 text-muted-foreground">Use an admin account of your rate limiter.</p>
          <form onSubmit={handleSubmit} className="space-y-4">
            <div className="space-y-2">
              <Label htmlFor="username">Username</Label>
              <Input id="username" name="username" autoComplete="username" required autoFocus />
            </div>
            <div className="space-y-2">
              <Label htmlFor="password">Password</Label>
              <Input id="password" name="password" type="password" autoComplete="current-password" required />
            </div>
            {error && <p role="alert" className="text-sm font-medium text-destructive">{error}</p>}
            <Button type="submit" className="w-full" disabled={isSubmitting}>
              {isSubmitting ? "Signing in..." : "Sign in"}
            </Button>
          </form>
        </div>
        <p className="max-w-sm text-sm text-muted-foreground">
          The first account is set with <code>ADMIN_USERNAME</code> and <code>ADMIN_PASSWORD</code> on the server.
        </p>
      </div>
      <LimitLine />
    </main>
  );
};

export default Login;
