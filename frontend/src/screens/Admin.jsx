import { useContext, useState } from 'react';
import { api } from '../api';
import { Ctx } from '../ctx';
import { useLoad } from '../useLoad';
import { Async, Card, Stat, Tag } from '../ui';
import { ago, LBL, plan } from '../helpers';
import HomeSachetAlerts from './HomeSachetAlerts';

function PlanCard({ p }) {
  if (!p) return null;

  return (
    <div className="ok">
      <b>AI allocation for {p.incident.title}</b>
      <br />

      {p.tasks.map((task) => (
        <div key={task.id}>
          ✔ {task.ngo} ({task.distance_km} km, ETA {task.eta_hours} h):{' '}
          {plan(task.plan)}
        </div>
      ))}

      {p.tasks.length === 0 && 'No NGO had stock.'}

      {Object.keys(p.shortfall).length > 0 && (
        <div>⚠ Still missing: {plan(p.shortfall)}</div>
      )}
    </div>
  );
}

function QueueCard({ i, onAllocate }) {
  return (
    <Card>
      <div className="row">
        <div>
          <h3>{i.title}</h3>
          <span className="mute">
            {i.people_affected} people · {ago(i.created_at)} · score{' '}
            {i.severity_score}
          </span>
        </div>
        <Tag text={i.severity} />
      </div>

      <div className="mute" style={{ margin: '6px 0' }}>
        Needs: {plan(i.needs)}
        <br />
        Status: <b>{LBL(i.status)}</b>
      </div>

      {i.status === 'open' && (
        <button
          className="btn sm"
          onClick={() => onAllocate(i.id)}
        >
          ⚡ AI Allocate
        </button>
      )}
    </Card>
  );
}

function useAllocate(reload) {
  const { toast } = useContext(Ctx);
  const [result, setResult] = useState(null);

  async function allocate(id) {
    try {
      setResult(await api(`/incidents/${id}/allocate`, 'POST'));
      toast('AI allocation done');
      reload();
    } catch (error) {
      toast(error.message);
    }
  }

  return [result, allocate];
}

export function AdminHome() {
  const state = useLoad(() =>
    Promise.all([
      api('/stats'),
      api('/incidents?status=open'),
    ]),
  );

  const [result, allocate] = useAllocate(state.reload);

  return (
    <>
      <HomeSachetAlerts />
      <Async state={state}>
        {([stats, incidents]) => (
          <>
          <div className="grid">
            <Stat label="Users" value={stats.users} />
            <Stat label="NGOs" value={stats.ngos} />
            <Stat label="Active Incidents" value={stats.active_incidents} />
            <Stat label="Resources" value={stats.resources} />
          </div>

          <PlanCard p={result} />

          <h3>Priority Request Queue</h3>

          {incidents.slice(0, 5).map((incident) => (
            <QueueCard
              key={incident.id}
              i={incident}
              onAllocate={allocate}
            />
          ))}

          {incidents.length === 0 && (
            <div className="card mute">No open incidents.</div>
          )}
          </>
        )}
      </Async>
    </>
  );
}

export function Incidents() {
  const state = useLoad(() => api('/incidents'));
  const [result, allocate] = useAllocate(state.reload);
  const [filter, setFilter] = useState('All');

  return (
    <>
      <div className="tabs" style={{ marginTop: -4 }}>
        {['All', 'Open', 'Critical'].map((value) => (
          <button
            key={value}
            className={filter === value ? 'on' : ''}
            onClick={() => setFilter(value)}
          >
            {value}
          </button>
        ))}
      </div>

      <PlanCard p={result} />

      <Async state={state}>
        {(allIncidents) => {
          const rows = allIncidents.filter((incident) => {
            if (filter === 'All') return true;
            if (filter === 'Open') return incident.status === 'open';
            return incident.severity === 'Critical';
          });

          return rows.length
            ? rows.map((incident) => (
                <QueueCard
                  key={incident.id}
                  i={incident}
                  onAllocate={allocate}
                />
              ))
            : <div className="card mute">Nothing here.</div>;
        }}
      </Async>
    </>
  );
}

export function Alerts() {
  const state = useLoad(() => api('/advanced/alerts'));
  const [refreshing, setRefreshing] = useState(false);
  const [refreshError, setRefreshError] = useState('');
  const [refreshMessage, setRefreshMessage] = useState('');

  async function refreshSachet() {
    setRefreshing(true);
    setRefreshError('');
    setRefreshMessage('');
    try {
      const feed = await api('/advanced/alerts/refresh', 'POST');
      if (feed.sachet_refresh_error) {
        setRefreshError('Refresh failed. Showing data from the last successful source refresh.');
      } else {
        setRefreshMessage('Sachet feed refreshed successfully.');
      }
      state.reload();
    } catch (error) {
      setRefreshError(error.message || 'Could not refresh the Sachet feed.');
    } finally {
      setRefreshing(false);
    }
  }

  return (
    <>
      <h3>All current active global Sachet alerts</h3>
      <p className="mute">
        Includes current Actual/Public alerts until their official CAP expiry.
        Expired, canceled, and superseded alerts are excluded.
      </p>
      <div className="row" style={{ flexWrap: 'wrap' }}>
        <span className="mute">
          The Sachet feed is read-only; refresh checks the official source.
        </span>
        <button
          className="btn sm"
          type="button"
          onClick={refreshSachet}
          disabled={refreshing}
        >
          {refreshing ? 'Refreshing...' : 'Refresh Sachet feed'}
        </button>
      </div>
      {refreshError && <div className="alert" role="alert">{refreshError}</div>}
      {refreshMessage && <div className="ok" role="status">{refreshMessage}</div>}

      <Async state={state}>
        {(feed) => {
          const sachetAlerts = feed?.official_sachet_alerts || [];
          const nasaObservations = feed?.nasa_observations || [];
          const refreshedAt = feed?.sachet_refreshed_at;
          const refreshedDate = refreshedAt ? new Date(refreshedAt) : null;
          const refreshTime = refreshedDate && !Number.isNaN(refreshedDate.getTime())
            ? refreshedDate.toLocaleString()
            : 'not available';

          return (
            <>
              <Card>
                <b role="status">
                  {sachetAlerts.length} current active global alert{sachetAlerts.length === 1 ? '' : 's'}
                </b>
                <p className="mute" style={{ marginTop: 6 }}>
                  Source refresh: {refreshTime}
                  {feed?.sachet_stale === true
                    ? ' - Stale; refresh to retry'
                    : feed?.sachet_stale === false
                      ? ' - Current'
                      : ' - Freshness unavailable'}
                </p>
                <p className="mute">
                  Source:{' '}
                  <a
                    href={feed?.sachet_source_url
                      || 'https://sachet.ndma.gov.in/cap_public_website/rss/rss_india.xml'}
                    target="_blank"
                    rel="noreferrer"
                  >
                    {feed?.sachet_source || 'NDMA Sachet CAP alert feed'}
                  </a>
                </p>
              </Card>
              {sachetAlerts.map((alert, index) => (
                <Card key={alert.id || alert.identifier || index}>
                  <b>{alert.event || alert.headline || 'Official alert'}</b>
                  <p>{alert.instruction || alert.description || ''}</p>
                  <span className="mute">
                    {alert.severity || 'Severity unknown'}
                    {' · '}
                    Sent {alert.sent_at || 'time unknown'}
                    {' · '}
                    Expires {alert.expires_at || 'unknown'}
                  </span>
                  {alert.source_url && (
                    <p>
                      <a
                        href={alert.source_url}
                        target="_blank"
                        rel="noreferrer"
                      >
                        View Sachet source
                      </a>
                    </p>
                  )}
                </Card>
              ))}

              {sachetAlerts.length === 0 && (
                <div className="card mute">
                  No current active global Sachet alerts were returned.
                </div>
              )}

              <h3>NASA observations</h3>
              <p className="mute">
                NASA entries are contextual observations, not official public warnings.
              </p>

              {nasaObservations.map((event) => (
                <Card key={`${event.source}-${event.id}`}>
                  <b>{event.title}</b>
                  <p className="mute">
                    {event.hazard || 'Hazard unknown'}
                    {' · '}
                    {event.observed_at || 'Observation time unknown'}
                  </p>
                  {event.source_url && (
                    <a
                      href={event.source_url}
                      target="_blank"
                      rel="noreferrer"
                    >
                      View NASA source
                    </a>
                  )}
                </Card>
              ))}

              {nasaObservations.length === 0 && (
                <div className="card mute">
                  No recent NASA observations were returned.
                </div>
              )}
            </>
          );
        }}
      </Async>
    </>
  );
}