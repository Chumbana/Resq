import { useContext, useEffect, useMemo, useState } from 'react';
import { api } from '../api';
import { Ctx } from '../ctx';

function isLocationAvailable(location) {
  return location?.lat != null && location?.lon != null
    && location.lat !== '' && location.lon !== ''
    && Number.isFinite(Number(location.lat)) && Number.isFinite(Number(location.lon));
}

function HospitalDetail({ hospital }) {
  const data = hospital.data || {};
  const phone = String(data.phone || '').replace(/[^\d+]/g, '');
  return (
    <div className="risk-detail">
      <dl>
        <div><dt>Address</dt><dd>{data.address || hospital.location_name || 'Not provided'}</dd></div>
        <div><dt>Listing status</dt><dd>{String(hospital.status || 'Not specified').replaceAll('_', ' ')}</dd></div>
        <div><dt>Emergency services</dt><dd>{data.emergency_services || 'Not provided'}</dd></div>
        <div><dt>Phone</dt><dd>{phone ? <a href={`tel:${phone}`}>{data.phone}</a> : 'Not provided'}</dd></div>
      </dl>
      <p className="risk-disclaimer">Confirm current services and availability with the facility before travelling.</p>
    </div>
  );
}

export default function RiskHospitalMap() {
  const { loc } = useContext(Ctx);
  const [search, setSearch] = useState('');
  const [selectedId, setSelectedId] = useState(null);
  const [reloadKey, setReloadKey] = useState(0);
  const [state, setState] = useState({ loading: true, hospitals: [], error: '' });
  const hasLocation = isLocationAvailable(loc);

  useEffect(() => {
    let active = true;
    if (!hasLocation) {
      setState({ loading: false, hospitals: [], error: '' });
      setSelectedId(null);
      return () => { active = false; };
    }

    setState((current) => ({ ...current, loading: true, error: '' }));
    api(`/advanced/hospitals?latitude=${Number(loc.lat)}&longitude=${Number(loc.lon)}&km=100`)
      .then((hospitals) => {
        if (!active) return;
        setState((current) => ({
          loading: false,
          hospitals: Array.isArray(hospitals) ? hospitals : current.hospitals,
          error: '',
        }));
      })
      .catch((error) => {
        if (!active) return;
        setState((current) => ({
          ...current,
          loading: false,
          error: error?.message || 'Hospital listings could not be loaded.',
        }));
      });

    return () => { active = false; };
  }, [hasLocation, loc?.lat, loc?.lon, reloadKey]);

  const hospitals = useMemo(() => {
    const query = search.trim().toLowerCase();
    return state.hospitals.filter((hospital) => [
      hospital.region, hospital.location_name, hospital.data?.name, hospital.data?.address,
      hospital.data?.phone, hospital.data?.emergency_services, hospital.status,
    ].some((value) => String(value || '').toLowerCase().includes(query)));
  }, [search, state.hospitals]);

  return (
    <section className="risk-dashboard" aria-labelledby="risk-dashboard-title">
      <header className="risk-dashboard-heading">
        <div>
          <h2 id="risk-dashboard-title">Nearby hospitals</h2>
        </div>
        <button type="button" className="intel-refresh" onClick={() => setReloadKey((key) => key + 1)} disabled={state.loading}>
          <span aria-hidden="true">{state.loading ? '◌' : '↻'}</span> {state.loading ? 'Loading' : 'Refresh'}
        </button>
      </header>
      <p className="risk-intro">
        Hospital listings are not verified for current availability. Confirm services with the facility before travelling.
      </p>

      <div className="risk-summary" aria-label="Nearby hospital search">
        <div><b>{hasLocation ? state.hospitals.length : '—'}</b><span>Nearby hospitals</span></div>
        <div><b>{hasLocation ? (loc.city || 'Selected location') : 'Location needed'}</b><span>Hospital search area</span></div>
      </div>

      <div className="risk-filters">
        <label>
          Search hospitals
          <input type="search" value={search} onChange={(event) => setSearch(event.target.value)} placeholder="Name, address, or service…" />
        </label>
      </div>

      {state.loading && <div className="intel-empty" role="status">Loading nearby hospitals…</div>}
      {!state.loading && !hasLocation && (
        <div className="intel-empty">Choose a location in ResQ to find hospital listings within 100 km.</div>
      )}
      {!state.loading && hasLocation && state.error && (
        <div className="intel-error" role="status">Hospital listings could not be loaded: {state.error}</div>
      )}
      {state.error && hospitals.length > 0 && (
        <div className="intel-stale-note" role="status">Showing previously loaded hospital listings because the latest request failed.</div>
      )}
      {!state.loading && !state.error && hasLocation && hospitals.length === 0 && (
        <div className="intel-empty">
          {state.hospitals.length ? 'No hospital listings match this search.' : 'No hospital listings were returned for this search area.'}
        </div>
      )}

      <div className="risk-record-list" aria-live="polite">
        {hospitals.map((hospital) => {
          const selected = String(selectedId) === String(hospital.id);
          const name = hospital.region || hospital.data?.name || 'Hospital listing';
          return (
            <article key={hospital.id} className={`risk-record${selected ? ' is-selected' : ''}`}>
              <button type="button" className="risk-record-toggle" aria-expanded={selected} onClick={() => setSelectedId(selected ? null : hospital.id)}>
                <span className="risk-record-marker" aria-hidden="true">＋</span>
                <span className="risk-record-main">
                  <b>{name}</b>
                  <small>{[hospital.location_name || hospital.data?.address, hospital.status?.replaceAll('_', ' ')].filter(Boolean).join(' · ') || 'Location or listing status not provided'}</small>
                </span>
                <span className="risk-record-arrow" aria-hidden="true">{selected ? '−' : '+'}</span>
              </button>
              {selected && <HospitalDetail hospital={hospital} />}
            </article>
          );
        })}
      </div>
    </section>
  );
}
