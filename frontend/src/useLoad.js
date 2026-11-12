import { useEffect, useState } from 'react';

/** Loads screen data on entry and refreshes it after a live update. */
export function useLoad(fn, deps = []) {
  const [s, setS] = useState({ data: null, error: '', loading: true });
  const [n, setN] = useState(0);
  useEffect(() => {
    let off = false;
    setS((x) => ({ ...x, loading: true }));
    fn().then((data) => !off && setS({ data, error: '', loading: false }))
        .catch((e) => !off && setS({ data: null, error: e.message, loading: false }));
    return () => { off = true; };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [...deps, n]);

  useEffect(() => {
    const refresh = () => setN((x) => x + 1);
    window.addEventListener('resq:live-update', refresh);
    return () => window.removeEventListener('resq:live-update', refresh);
  }, []);

  return { ...s, reload: () => setN((x) => x + 1) };
}
