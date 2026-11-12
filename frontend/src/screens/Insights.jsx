import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { api } from '../api';
import { Stat } from '../ui';
import { feedSyncState, formatFeedRefreshResult, providerSyncState } from './feedStatus';

const EMPTY_EVENTS = { events: [], last_sync: {}, source_note: '' };
const HAZARDS = ['All hazards', 'earthquake', 'flood', 'cyclone', 'wildfire', 'volcano', 'storm'];
const STATUSES = ['All statuses', 'open', 'closed'];
const SEVERITIES = ['All levels', 'red', 'orange', 'yellow', 'green'];

function formatTime(value) {
  if (!value) return 'Time unavailable';
  const date = new Date(value);
  return Number.isNaN(date.getTime())
    ? 'Time unavailable'
    : new Intl.DateTimeFormat(undefined, { dateStyle: 'medium', timeStyle: 'short' }).format(date);
}

function since(value) {
  if (!value) return 'Not synced yet';
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) return 'Sync time unavailable';
  const minutes = Math.max(0, Math.round((Date.now() - date.getTime()) / 60000));
  return minutes < 1 ? 'Just now' : minutes < 60 ? `${minutes}m ago` : `${Math.floor(minutes / 60)}h ago`;
}

function severityColor(value = '') {
  const level = String(value).toLowerCase();
  if (/red|extreme|critical|severe/.test(level)) return '#e5484d';
  if (/orange|high|warning/.test(level)) return '#d88700';
  if (/yellow|moderate|medium/.test(level)) return '#9a7700';
  if (/green|low|minor/.test(level)) return '#138675';
  return '#6b7f86';
}

function displaySeverity(event) {
  return event?.official_alert_level || 'Level not provided';
}

function safeImageUrl(value) {
  if (!value) return '';
  try {
    const url = new URL(value);
    return url.protocol === 'https:' ? url.href : '';
  } catch {
    return '';
  }
}

function SourceStatus({ source, status }) {
  const state = providerSyncState(status);
  const detail = state === 'error'
    ? `Sync issue · last success ${since(status?.last_success_at)}`
    : state === 'healthy'
      ? `Last successful sync ${since(status?.last_success_at)}`
      : status?.last_attempt_at
        ? `No successful sync · last attempt ${since(status.last_attempt_at)}`
        : 'Never synced';
  return (
    <div className={`intel-source-status is-${state}`}>
      <span className="intel-source-dot" aria-hidden="true" />
      <div>
        <b>{source}</b>
        <span>{detail}</span>
        {state === 'error' && status?.last_attempt_at && (
          <small className="intel-source-error">Last attempt {since(status.last_attempt_at)}</small>
        )}
        {state === 'error' && <small className="intel-source-error">{status.last_error}</small>}
      </div>
      <span className="intel-source-count">{status?.records_updated ?? '—'}</span>
    </div>
  );
}

function EventStory({ event, selected, onSelect }) {
  const level = displaySeverity(event);
  const image = safeImageUrl(event.image_url);
  const title = event.title || `${event.type || 'Disaster'} event`;
  return (
    <article className={`intel-story${selected ? ' is-selected' : ''}`}>
      {image && (
        <img className="intel-story-image" src={image} alt="" loading="lazy" referrerPolicy="no-referrer" />
      )}
      <div className="intel-story-content">
        <div className="intel-story-meta">
          <span className="intel-source-label">{event.source || 'External source'}</span>
          <span className="intel-story-date">{formatTime(event.event_time)}</span>
        </div>
        <button type="button" className="intel-story-title" aria-expanded={selected} onClick={() => onSelect(event.id)}>
          {title}
        </button>
        <div className="intel-story-tags">
          <span className="intel-type">{event.type || 'Event'}</span>
          <span className="intel-level" style={{ '--level-color': severityColor(level) }}>{level}</span>
          <span className={`intel-status${String(event.status).toLowerCase() === 'closed' ? ' is-closed' : ''}`}>
            {event.status || 'Status unknown'}
          </span>
        </div>
        <p className="intel-story-summary">
          {event.impact || event.description || 'The source does not provide an additional event summary.'}
        </p>
        <div className="intel-story-location">
          <span aria-hidden="true">⌖</span>
          {event.affected_area || event.location || 'Location not reported'}
        </div>
        {selected && (
          <div className="intel-event-detail">
            {event.description && event.impact && <p>{event.description}</p>}
            <dl>
              <div><dt>Source</dt><dd>{event.source || '—'}</dd></div>
              <div><dt>Source updated</dt><dd>{formatTime(event.source_updated_at)}</dd></div>
              <div><dt>Last synchronized</dt><dd>{formatTime(event.last_synced_at)}</dd></div>
              <div><dt>Risk score</dt><dd>Not available for provider events</dd></div>
            </dl>
            <p className="intel-risk-note">{event.risk_score_note || 'Official source alert levels are not AI risk predictions.'}</p>
            {event.source_url && (
              <a className="intel-source-link" href={event.source_url} target="_blank" rel="noopener noreferrer">
                Open original {event.source || 'event'} record <span aria-hidden="true">↗</span>
              </a>
            )}
          </div>
        )}
      </div>
    </article>
  );
}

function SachetStory({ alert }) {
  const title = alert.headline || alert.event || 'Official public alert';
  return (
    <article className="intel-alert-story">
      <div className="intel-alert-topline">
        <span className="intel-source-label">NDMA · SACHET</span>
        <span className="intel-level" style={{ '--level-color': severityColor(alert.severity) }}>
          {alert.severity || 'Severity not provided'}
        </span>
      </div>
      <h3>{title}</h3>
      <p>{alert.instruction || alert.description || 'Follow the instructions in the official alert.'}</p>
      {(alert.areas || []).length > 0 && <div className="intel-story-location">⌖ {(alert.areas || []).join(' · ')}</div>}
      <div className="intel-alert-timing">
        <span>Issued {formatTime(alert.sent_at)}</span>
        <span>Expires {formatTime(alert.expires_at)}</span>
      </div>
      {alert.source_url && (
        <a className="intel-source-link" href={alert.source_url} target="_blank" rel="noopener noreferrer">
          Verify on official source <span aria-hidden="true">↗</span>
        </a>
      )}
    </article>
  );
}

export default function Insights() {
  const [filters, setFilters] = useState({ days: '365', type: '', status: '', severity: '', state: '', district: '' });
  const [appliedFilters, setAppliedFilters] = useState(filters);
  const [search, setSearch] = useState('');
  const [eventsData, setEventsData] = useState(EMPTY_EVENTS);
  const [sachetData, setSachetData] = useState(null);
  const [errors, setErrors] = useState({ events: '', alerts: '' });
  const [loading, setLoading] = useState(true);
  const [refreshing, setRefreshing] = useState(false);
  const [refreshMessage, setRefreshMessage] = useState('');
  const [selectedId, setSelectedId] = useState(null);
  const requestId = useRef(0);

  const query = useMemo(() => {
    const params = new URLSearchParams();
    params.set('days', appliedFilters.days || '365');
    ['type', 'status', 'severity', 'state', 'district'].forEach((key) => {
      if (appliedFilters[key]?.trim()) params.set(key, appliedFilters[key].trim());
    });
    return params.toString();
  }, [appliedFilters]);

  const loadFeeds = useCallback(async () => {
    const currentRequest = ++requestId.current;
    setLoading(true);
    const [eventsResult, sachetResult] = await Promise.allSettled([
      api(`/disaster-intel/events?${query}`),
      api('/advanced/alerts'),
    ]);
    if (currentRequest !== requestId.current) return;

    setErrors({
      events: eventsResult.status === 'rejected' ? eventsResult.reason.message : '',
      alerts: sachetResult.status === 'rejected' ? sachetResult.reason.message : '',
    });
    if (eventsResult.status === 'fulfilled') {
      const result = eventsResult.value || {};
      setEventsData({
        events: Array.isArray(result.events) ? result.events : [],
        last_sync: result.last_sync && typeof result.last_sync === 'object' ? result.last_sync : {},
        source_note: result.source_note || '',
      });
    }
    if (sachetResult.status === 'fulfilled') setSachetData(sachetResult.value || {});
    setLoading(false);
  }, [query]);

  useEffect(() => {
    loadFeeds();
    const interval = window.setInterval(loadFeeds, 5 * 60 * 1000);
    return () => {
      requestId.current += 1;
      window.clearInterval(interval);
    };
  }, [loadFeeds]);

  const visibleEvents = useMemo(() => {
    const needle = search.trim().toLowerCase();
    if (!needle) return eventsData.events;
    return eventsData.events.filter((event) =>
      [event.title, event.type, event.source, event.location, event.affected_area, event.description, event.impact]
        .some((value) => String(value || '').toLowerCase().includes(needle)),
    );
  }, [eventsData.events, search]);

  async function refreshNow() {
    setRefreshing(true);
    setRefreshMessage('');
    try {
      const result = await api('/disaster-intel/refresh', 'POST');
      await loadFeeds();
      setRefreshMessage(formatFeedRefreshResult(result));
    } catch (error) {
      setRefreshMessage(error.message || 'Could not refresh the feeds.');
    } finally {
      setRefreshing(false);
    }
  }

  function applyFilters(event) {
    event.preventDefault();
    setAppliedFilters({ ...filters });
  }

  const activeAlerts = Array.isArray(sachetData?.official_sachet_alerts)
    ? sachetData.official_sachet_alerts
    : [];
  const syncStatus = eventsData.last_sync || {};
  const eventCount = visibleEvents.length;
  const openCount = visibleEvents.filter((event) => String(event.status).toLowerCase() === 'open').length;
  const sources = ['GDACS', 'EONET'];
  const feedsState = feedSyncState(syncStatus, sources);
  const feedLabel = loading
    ? 'CHECKING FEEDS'
    : feedsState === 'healthy'
      ? 'FEEDS HEALTHY'
      : feedsState === 'error'
        ? 'SYNC ISSUE'
        : 'STATUS UNKNOWN';

  return (
    <div className="intel-page">
      <header className="intel-masthead">
        <div className="intel-masthead-top">
          <span className="intel-kicker">RESQ · DISASTER INTELLIGENCE</span>
          <span className={`intel-live-mark is-${feedsState}`}><i /> {feedLabel}</span>
        </div>
        <h1>Disaster news,<br /><em>grounded in sources.</em></h1>
        <p>Official public alerts and global event observations, with clear source attribution—not a prediction of future risk.</p>
        <div className="intel-masthead-bottom">
          <span>FIELD DESK <b>01</b></span>
          <span>LIVE FEEDS <b>GDACS · NASA EONET · NDMA SACHET</b></span>
        </div>
      </header>

      <section className="intel-briefing" aria-labelledby="official-alerts-heading">
        <div className="intel-section-heading">
          <div>
            <span className="intel-kicker">PUBLIC WARNING · OFFICIAL</span>
            <h2 id="official-alerts-heading">NDMA Sachet alerts</h2>
          </div>
          <span className="intel-count">{activeAlerts.length} ACTIVE</span>
        </div>
        <p className="intel-section-intro">CAP alerts distributed through India’s official Sachet feed. These are separate from satellite observations.</p>
        {errors.alerts && <div className="intel-error" role="status">Official alerts could not be loaded: {errors.alerts}</div>}
        {!errors.alerts && !activeAlerts.length && (
          <div className="intel-empty">
            {loading ? 'Checking the latest official alert feed…' : 'No active Sachet alerts were returned for this account or its subscribed regions.'}
          </div>
        )}
        {activeAlerts.map((alert) => <SachetStory key={alert.id} alert={alert} />)}
        {sachetData?.note && <p className="intel-source-note">{sachetData.note}</p>}
      </section>

      <div className="intel-overview">
        <Stat label="Filtered source events" value={eventCount} />
        <Stat label="Reported open" value={openCount} />
        <Stat label="Official alerts" value={activeAlerts.length} />
      </div>

      <section className="intel-source-strip" aria-label="Feed synchronization status">
        <div className="intel-source-strip-heading">
          <span className="intel-kicker">FEED DESK</span>
          <span>Last successful sync · record count</span>
        </div>
        <div className="intel-source-grid">
          {sources.map((source) => <SourceStatus key={source} source={source} status={syncStatus[source]} />)}
        </div>
        {Object.values(syncStatus).some((status) => status?.last_error) && (
          <p className="intel-source-note">One or more providers reported a sync issue. Previously synchronized records may still be shown.</p>
        )}
      </section>

      <section className="intel-feed-section">
        <div className="intel-section-heading">
          <div>
            <span className="intel-kicker">GLOBAL MONITOR · OBSERVATIONS</span>
            <h2>Latest source reports</h2>
          </div>
          <button type="button" className="intel-refresh" onClick={refreshNow} disabled={refreshing}>
            <span aria-hidden="true">{refreshing ? '◌' : '↻'}</span> {refreshing ? 'Refreshing' : 'Refresh'}
          </button>
        </div>
        <p className="intel-section-intro">GDACS and NASA EONET event records. Source alert levels are shown as published; they are not ResQ AI risk scores.</p>
        <form className="intel-filters" onSubmit={applyFilters}>
          <label>
            Time window
            <select value={filters.days} onChange={(event) => setFilters({ ...filters, days: event.target.value })}>
              <option value="30">30 days</option><option value="90">90 days</option><option value="365">1 year</option><option value="1095">3 years</option>
            </select>
          </label>
          <label>
            Hazard type
            <select value={filters.type} onChange={(event) => setFilters({ ...filters, type: event.target.value })}>
              {HAZARDS.map((type) => <option key={type} value={type === 'All hazards' ? '' : type}>{type === 'All hazards' ? type : type[0].toUpperCase() + type.slice(1)}</option>)}
            </select>
          </label>
          <label>
            Source status
            <select value={filters.status} onChange={(event) => setFilters({ ...filters, status: event.target.value })}>
              {STATUSES.map((status) => <option key={status} value={status === 'All statuses' ? '' : status}>{status === 'All statuses' ? status : status[0].toUpperCase() + status.slice(1)}</option>)}
            </select>
          </label>
          <label>
            Official level
            <select value={filters.severity} onChange={(event) => setFilters({ ...filters, severity: event.target.value })}>
              {SEVERITIES.map((severity) => <option key={severity} value={severity === 'All levels' ? '' : severity}>{severity === 'All levels' ? severity : severity[0].toUpperCase() + severity.slice(1)}</option>)}
            </select>
          </label>
          <label>
            State / area
            <input value={filters.state} onChange={(event) => setFilters({ ...filters, state: event.target.value })} placeholder="e.g. Odisha" />
          </label>
          <label>
            District
            <input value={filters.district} onChange={(event) => setFilters({ ...filters, district: event.target.value })} placeholder="Optional" />
          </label>
          <div className="intel-filter-actions">
            <button type="submit" className="intel-apply">Apply filters</button>
            <button type="button" className="intel-clear" onClick={() => {
              const cleared = { days: '365', type: '', status: '', severity: '', state: '', district: '' };
              setFilters(cleared);
              setAppliedFilters(cleared);
              setSearch('');
            }}>Clear</button>
          </div>
        </form>

        <label className="intel-search-label">
          Search report text
          <input type="search" value={search} onChange={(event) => setSearch(event.target.value)} placeholder="Search title, area, source…" />
        </label>
        {refreshMessage && <p className="intel-refresh-message" role="status">{refreshMessage}</p>}
        {eventsData.source_note && <p className="intel-source-note">{eventsData.source_note}</p>}
        {errors.events && <div className="intel-error" role="status">Event reports could not be loaded: {errors.events}</div>}
        {errors.events && eventsData.events.length > 0 && (
          <div className="intel-stale-note" role="status">
            Showing {eventsData.events.length} previously loaded event records; the latest request failed.
          </div>
        )}
        {!errors.events && loading && (
          <div className="intel-empty" role="status">
            {eventsData.events.length ? 'Updating source reports… previously loaded reports remain visible.' : 'Loading source reports…'}
          </div>
        )}
        {!errors.events && !loading && visibleEvents.length === 0 && (
          <div className="intel-empty">
            {eventsData.events.length ? 'No reports match the current filters.' : 'No GDACS or NASA EONET records are available for this time window.'}
          </div>
        )}
        <div className="intel-stories" aria-live="polite">
          {visibleEvents.map((event) => (
            <EventStory
              key={event.id}
              event={event}
              selected={String(selectedId) === String(event.id)}
              onSelect={(id) => setSelectedId((current) => String(current) === String(id) ? null : id)}
            />
          ))}
        </div>
      </section>

      <footer className="intel-footer">
        <span>RESQ SOURCE DESK</span>
        <p>Confirm coverage, status and response instructions with the linked official source. This dashboard does not replace emergency services or official alerts.</p>
      </footer>
    </div>
  );
}
