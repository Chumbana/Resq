import { apiUrl, DEMO_MODE, getToken } from '../api';

const wait = (ms, signal) => new Promise((resolve) => {
  if (signal.aborted) return resolve();
  const done = () => {
    clearTimeout(timer);
    signal.removeEventListener('abort', done);
    resolve();
  };
  const timer = setTimeout(done, ms);
  signal.addEventListener('abort', done, { once: true });
});

/** Authenticated SSE client. Bearer tokens are sent in a header, never in the URL. */
export async function runLiveUpdates(onRefresh, signal) {
  if (DEMO_MODE) return;
  let retryMs = 1000;

  while (!signal.aborted) {
    const token = getToken();
    if (!token) return;

    try {
      const response = await fetch(apiUrl('/api/live/stream'), {
        headers: { Authorization: `Bearer ${token}`, Accept: 'text/event-stream' },
        signal,
      });
      if (response.status === 401) {
        window.dispatchEvent(new Event('resq:session-expired'));
        return;
      }
      if (!response.ok || !response.body) throw new Error(`Live stream returned ${response.status}`);

      retryMs = 1000;
      const reader = response.body.getReader();
      const decoder = new TextDecoder();
      let buffer = '';

      while (!signal.aborted) {
        const { value, done } = await reader.read();
        if (done) break;
        buffer += decoder.decode(value, { stream: true }).replace(/\r\n/g, '\n');
        let boundary;
        while ((boundary = buffer.indexOf('\n\n')) >= 0) {
          const frame = buffer.slice(0, boundary);
          buffer = buffer.slice(boundary + 2);
          const eventName = frame.split('\n').find((line) => line.startsWith('event:'))?.slice(6).trim();
          const data = frame.split('\n').filter((line) => line.startsWith('data:'))
            .map((line) => line.slice(5).trim()).join('\n');
          if (eventName === 'refresh' && data) {
            try { onRefresh(JSON.parse(data)); } catch { /* Ignore malformed events. */ }
          }
        }
      }
    } catch (error) {
      if (signal.aborted || error?.name === 'AbortError') return;
    }

    await wait(retryMs, signal);
    retryMs = Math.min(retryMs * 2, 15000);
  }
}
