import { useContext, useEffect, useRef } from 'react';
import { api } from '../api';
import { Ctx } from '../ctx';
import { useLoad } from '../useLoad';

const REFRESH_INTERVAL = 5 * 60 * 1000;

function alertSummary(alert, title) {
  const summary = alert.instruction || alert.description || alert.headline || '';
  const compact = String(summary).replace(/\s+/g, ' ').trim();
  if (compact.toLowerCase() === String(title || '').trim().toLowerCase()) return '';
  return compact.length > 200 ? `${compact.slice(0, 197).trimEnd()}…` : compact;
}

function alertArea(alert) {
  const areas = Array.isArray(alert.areas) ? alert.areas.filter(Boolean) : [];
  return areas.slice(0, 2).join(' · ')
    || alert.subscription_region
    || '';
}

function severityClass(severity) {
  const value = String(severity || '').toLowerCase();
  if (['extreme', 'severe', 'high', 'critical'].includes(value)) return 'critical';
  if (['moderate', 'medium'].includes(value)) return 'moderate';
  if (['minor', 'low'].includes(value)) return 'minor';
  return 'unknown';
}

function formatTime(value) {
  if (!value) return '';
  const date = new Date(value);
  return Number.isNaN(date.getTime())
    ? String(value)
    : new Intl.DateTimeFormat(undefined, { dateStyle: 'medium', timeStyle: 'short' }).format(date);
}

export default function HomeSachetAlerts() {
  const { loc, user } = useContext(Ctx);
  const latitude = Number(loc?.lat);
  const longitude = Number(loc?.lon);
  const hasLocation = Number.isFinite(latitude) && Number.isFinite(longitude);
  const useNearbyFeed = user?.role !== 'admin' && hasLocation;
  const state = useLoad(
    () => useNearbyFeed
      ? api('/sachet/alerts/nearby', 'POST', {
        latitude,
        longitude,
      })
      : api('/advanced/alerts'),
    [user?.role, useNearbyFeed, latitude, longitude],
  );
  const reloadRef = useRef(state.reload);

  useEffect(() => {
    reloadRef.current = state.reload;
  }, [state.reload]);

  useEffect(() => {
    const timer = setInterval(() => reloadRef.current(), REFRESH_INTERVAL);
    return () => clearInterval(timer);
  }, []);

  const response = state.data;
  const sourceAlerts = Array.isArray(response?.matching_alerts)
    ? response.matching_alerts
    : Array.isArray(response?.official_sachet_alerts)
      ? response.official_sachet_alerts
      : [];
  const seen = new Set();
  const alerts = sourceAlerts.filter((alert) => {
    const id = String(alert?.id || '').trim();
    if (!id) return true;
    if (seen.has(id)) return false;
    seen.add(id);
    return true;
  });

  return (
    <section className="home-sachet" aria-labelledby="home-sachet-title">
      <header className="home-sachet-heading">
        <div>
          <span className="home-sachet-kicker">OFFICIAL ALERTS · SACHET</span>
          <h2 id="home-sachet-title">Current alerts</h2>
        </div>
        {response?.stale && <span className="home-sachet-stale">Feed may be out of date</span>}
      </header>

      {state.loading && !response && (
        <p className="home-sachet-status" role="status">Checking the Sachet alert feed…</p>
      )}

      {state.error && (
        <div className="home-sachet-status" role="status">
          <span>Could not load official alerts: {state.error}</span>
          <button type="button" className="btn sm gray" onClick={state.reload}>Retry</button>
        </div>
      )}

      {!state.loading && !state.error && alerts.length === 0 && (
        <p className="home-sachet-status" role="status">
          No active Sachet alerts {useNearbyFeed ? 'matched to this location.' : 'are available for your alert regions.'}
        </p>
      )}

      {alerts.map((alert, index) => {
        const title = alert.event || alert.headline || 'Official alert';
        const summary = alertSummary(alert, title);
        const area = alertArea(alert);
        const sentAt = formatTime(alert.sent_at);
        const expiresAt = formatTime(alert.expires_at);

        return (
          <article
            className={`home-sachet-item home-sachet-${severityClass(alert.severity)}`}
            key={alert.id || `${title}-${index}`}
          >
            <div className="home-sachet-item-heading">
              <h3>{title}</h3>
              <span className="home-sachet-severity">{alert.severity || 'Severity unknown'}</span>
            </div>
            {summary && <p className="home-sachet-summary">{summary}</p>}
            <div className="home-sachet-meta">
              {area && <span>{area}</span>}
              {sentAt && <span>Sent {sentAt}</span>}
              {expiresAt && <span>Expires {expiresAt}</span>}
            </div>
            {alert.approximate_match && (
              <p className="home-sachet-note">Approximate area match; confirm exact coverage in the official alert.</p>
            )}
            {alert.source_url && (
              <a href={alert.source_url} target="_blank" rel="noreferrer">
                View official Sachet alert
              </a>
            )}
          </article>
        );
      })}

      {response?.updated_at && (
        <p className="home-sachet-updated">Sachet feed updated {formatTime(response.updated_at)}</p>
      )}
    </section>
  );
}
