import { createContext, useContext, useState, useEffect, useRef, ReactNode } from 'react';
import { compareMetrics, MAX_SAMPLES, type KeyActivity, type Sample } from '@/lib/traffic';
import { rateLimiterApi, SystemMetrics } from '@/services/rateLimiterApi';

interface AppContextType {
  /** Requests per second between polls, oldest first */
  samples: Sample[];
  /** What changed per key between polls, newest first */
  activity: KeyActivity[];
  realtimeMetrics: SystemMetrics | null;
  isConnected: boolean;
}

const POLL_MS = 5000;

/** Only someone who set this in the browser's storage has it off */
const autoRefresh = () => {
  try {
    return (JSON.parse(localStorage.getItem('appPreferences') ?? '{}') as { autoRefresh?: boolean }).autoRefresh !== false;
  } catch {
    return true;
  }
};

const AppContext = createContext<AppContextType | undefined>(undefined);

export function AppProvider({ children }: { children: ReactNode }) {
  const [realtimeMetrics, setRealtimeMetrics] = useState<SystemMetrics | null>(null);
  const [isConnected, setIsConnected] = useState(false);
  const [samples, setSamples] = useState<Sample[]>([]);
  const [activity, setActivity] = useState<KeyActivity[]>([]);
  const previousRef = useRef<{ at: number; metrics: SystemMetrics } | null>(null);

  // Poll metrics. The next poll waits for the answer, so a slow one can never overwrite a newer one
  useEffect(() => {
    if (!autoRefresh()) return;
    let timer: ReturnType<typeof setTimeout>;
    let stopped = false;

    const poll = async () => {
      try {
        const metrics = await rateLimiterApi.getMetrics();
        if (stopped) return;
        const at = Date.now();
        setRealtimeMetrics(metrics);
        setIsConnected(true);
        if (previousRef.current) {
          const { sample, activity: changes } = compareMetrics(previousRef.current, { at, metrics });
          setSamples((prev) => [...prev, sample].slice(-MAX_SAMPLES));
          setActivity((prev) => [...changes, ...prev].slice(0, 200));
        }
        previousRef.current = { at, metrics };
      } catch (error) {
        if (stopped) return;
        console.error('Failed to fetch metrics:', error);
        setIsConnected(false);
      }
      timer = setTimeout(() => void poll(), POLL_MS);
    };

    void poll();

    return () => {
      stopped = true;
      clearTimeout(timer);
    };
  }, []);

  return (
    <AppContext.Provider
      value={{ samples, activity, realtimeMetrics, isConnected }}
    >
      {children}
    </AppContext.Provider>
  );
}

export function useApp() {
  const context = useContext(AppContext);
  if (!context) {
    throw new Error('useApp must be used within AppProvider');
  }
  return context;
}
