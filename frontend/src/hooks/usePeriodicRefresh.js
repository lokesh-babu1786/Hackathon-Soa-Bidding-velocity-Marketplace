import { useEffect, useRef } from 'react';

/**
 * Custom hook to execute a callback periodically (REST polling)
 * @param {Function} callback - Async/sync function to execute on each tick
 * @param {number} intervalMs - Polling interval in milliseconds (default: 3000ms)
 * @param {boolean} enabled - Whether periodic refresh is active
 */
export const usePeriodicRefresh = (callback, intervalMs = 3000, enabled = true) => {
  const savedCallback = useRef(callback);

  useEffect(() => {
    savedCallback.current = callback;
  }, [callback]);

  useEffect(() => {
    if (!enabled) return;

    // Run callback immediately when enabled, interval, or callback identity changes
    savedCallback.current();

    const id = setInterval(() => {
      savedCallback.current();
    }, intervalMs);

    return () => clearInterval(id);
  }, [callback, intervalMs, enabled]);
};
