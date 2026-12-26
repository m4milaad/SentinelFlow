import { createContext, useContext, useState, useEffect, useRef, ReactNode } from 'react';
import { compareMetrics, MAX_SAMPLES, type KeyActivity, type Sample } from '@/lib/traffic';
import { rateLimiterApi, SystemMetrics } from '@/services/rateLimiterApi';

interface AppState {
  /** Requests per second between polls, oldest first */
  samples: Sample[];
  /** What changed per key between polls, newest first */
  activity: KeyActivity[];
  realtimeMetrics: SystemMetrics | null;
  userPreferences: {
    theme: 'light' | 'dark' | 'system';
    defaultTimeRange: string;
    autoRefresh: boolean;
  };
  isConnected: boolean;
}

interface AppContextType extends AppState {
  updatePreferences: (prefs: Partial<AppState['userPreferences']>) => void;
  refreshData: () => void;
}

const AppContext = createContext<AppContextType | undefined>(undefined);

export function AppProvider({ children }: { children: ReactNode }) {
  const [realtimeMetrics, setRealtimeMetrics] = useState<AppState['realtimeMetrics']>(null);
  const [userPreferences, setUserPreferences] = useState<AppState['userPreferences']>({
    theme: 'light',
    defaultTimeRange: '24h',
    autoRefresh: true,
  });
  const [isConnected, setIsConnected] = useState(false);
  const [samples, setSamples] = useState<Sample[]>([]);
  const [activity, setActivity] = useState<KeyActivity[]>([]);
  const previousRef = useRef<{ at: number; metrics: SystemMetrics } | null>(null);

  // Load preferences from localStorage
  useEffect(() => {
    const savedPrefs = localStorage.getItem('appPreferences');
    if (savedPrefs) {
      try {
        setUserPreferences(JSON.parse(savedPrefs) as AppState['userPreferences']);
      } catch (e) {
        console.error('Failed to load preferences:', e);
      }
    }
  }, []);

  // Save preferences to localStorage
  useEffect(() => {
    localStorage.setItem('appPreferences', JSON.stringify(userPreferences));
  }, [userPreferences]);

  // Poll metrics for real-time updates
  useEffect(() => {
    if (!userPreferences.autoRefresh) {
      setIsConnected(false);
      return;
    }

    const fetchMetrics = async () => {
      try {
        const metrics = await rateLimiterApi.getMetrics();
        const at = Date.now();
        setRealtimeMetrics(metrics);
        setIsConnected(true);
        // Two polls come at once when a paused tab wakes up; a rate over that moment would be a false spike
        if (previousRef.current && at - previousRef.current.at < 2000) return;
        if (previousRef.current) {
          const { sample, activity: changes } = compareMetrics(previousRef.current, { at, metrics });
          setSamples((prev) => [...prev, sample].slice(-MAX_SAMPLES));
          setActivity((prev) => [...changes, ...prev].slice(0, 200));
        }
        previousRef.current = { at, metrics };
      } catch (error) {
        console.error('Failed to fetch metrics:', error);
        setIsConnected(false);
      }
    };

    // Initial fetch
    void fetchMetrics();

    // Poll every 5 seconds
    const intervalId = setInterval(fetchMetrics, 5000);

    return () => {
      if (intervalId) {
        clearInterval(intervalId);
      }
    };
  }, [userPreferences.autoRefresh]);

  const updatePreferences = (prefs: Partial<AppState['userPreferences']>) => {
    setUserPreferences((prev) => ({ ...prev, ...prefs }));
  };

  const refreshData = () => {
    // Trigger a manual refresh of all data
    window.location.reload();
  };

  return (
    <AppContext.Provider
      value={{
        samples,
        activity,
        realtimeMetrics,
        userPreferences,
        isConnected,
        updatePreferences,
        refreshData,
      }}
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
