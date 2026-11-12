import { useContext, useEffect, useState } from 'react';
import { api, apiMultipart, apiUrl, getToken } from '../api';
import { Ctx } from '../ctx';
import { ago, LBL } from '../helpers';
import { getCurrentLocation } from '../location';
import LocationField, { hasValidCoordinates, PlaceName } from '../LocationName';
import { isPlaceLabelUsable } from './weatherModel';
import { useLoad } from '../useLoad';
import { Async, Card, Stat, Tag } from '../ui';

export function OfficialAlerts() {
  const { user, setLoc } = useContext(Ctx);
  const feedState = useLoad(() => api('/advanced/alerts'));
  const [alertLocation, setAlertLocation] = useState(null);
  const [sachet, setSachet] = useState(null);
  const [sachetError, setSachetError] = useState('');
  const [locating, setLocating] = useState(false);

  useEffect(() => {
    if (!alertLocation) return undefined;
    let cancelled = false;
    let loading = false;
    const loadNearbyAlerts = async () => {
      if (loading) return;
      loading = true;
      try {
        const response = await api('/sachet/alerts/nearby', 'POST', alertLocation);
        if (!cancelled) {
          setSachet(response);
          setSachetError('');
        }
      } catch (error) {
        if (!cancelled) setSachetError(error.message);
      } finally {
        loading = false;
      }
    };
    loadNearbyAlerts();
    const interval = setInterval(loadNearbyAlerts, 5 * 60 * 1000);
    return () => {
      cancelled = true;
      clearInterval(interval);
    };
  }, [alertLocation]);

  async function checkNearby() {
    setLocating(true);
    setSachetError('');
    try {
      const location = await getCurrentLocation();
      setLoc((current) => ({ ...current, ...location }));
      setAlertLocation({ latitude: location.lat, longitude: location.lon });
    } catch (error) {
      setSachetError(error.message);
    } finally {
      setLocating(false);
    }
  }

  return (
    <>
      {user?.role === 'user' && (
        <Card>
          <h3>Alerts near you</h3>
          <p className="mute" style={{ margin: '6px 0 10px' }}>
            Check the official NDMA Sachet feed for alerts covering your current area.
            Coordinates are sent for matching only when you choose to check.
            If boundary data is unavailable, OpenStreetMap may be used for an
            approximate area-name match.
          </p>
          <button className="btn sm gray" onClick={checkNearby} disabled={locating}>
            {locating ? 'Checking location…' : alertLocation ? 'Refresh my alert location' : '📍 Check alerts near me'}
          </button>
          {sachetError && <div className="alert" role="status" style={{ marginTop: 10 }}>{sachetError}</div>}
          {sachet && (
            <div aria-live="polite">
              <p className="mute" style={{ marginTop: 8 }}>
                Feed updated {sachet.updated_at ? ago(sachet.updated_at) : 'time unknown'}
                {sachet.stale ? ' · feed may be out of date' : ''}
              </p>
              {sachet.matching_alerts?.length
                ? sachet.matching_alerts.map((alert) => (
                    <div className="alert" key={alert.id} style={{ marginTop: 8 }}>
                      <b>{alert.event || 'Official alert'} · {alert.severity || 'Severity unknown'}</b>
                      <p style={{ marginTop: 4 }}>{alert.headline}</p>
                      {alert.instruction && <p style={{ marginTop: 4 }}>{alert.instruction}</p>}
                      {alert.approximate_match && (
                        <p style={{ marginTop: 4 }}>
                          <b>Approximate area-name match.</b> Check the official alert for exact coverage.
                        </p>
                      )}
                      <span className="mute">
                        {(alert.areas || []).join(', ')} · {alert.sender || 'Source unknown'} ·
                        {' '}Expires {alert.expires_at ? new Date(alert.expires_at).toLocaleString() : 'unknown'}
                      </span>
                      {alert.source_url && (
                        <a href={alert.source_url} target="_blank" rel="noreferrer" style={{ display: 'block', marginTop: 4 }}>
                          View official alert
                        </a>
                      )}
                    </div>
                  ))
                : <p className="mute" style={{ marginTop: 8 }}>No active Sachet alerts matched this location in the current feed.</p>}
              {sachet.note && <p className="mute" style={{ marginTop: 8 }}>{sachet.note}</p>}
              {sachet.source_url && <a href={sachet.source_url} target="_blank" rel="noreferrer">Sachet feed source</a>}
            </div>
          )}
        </Card>
      )}

      <section>
        <h3>Official regional alerts</h3>
        <p className="mute">Sachet provides official public alerts. Feed time and staleness are shown when supplied.</p>
        <Async state={feedState}>
          {(feed) => {
            const official = feed?.official_sachet_alerts || [];
            const observations = feed?.nasa_observations || [];
            return (
              <>
                {official.map((alert, index) => (
                  <Card key={alert.id || index}>
                    <div className="row">
                      <b>{alert.event || alert.headline || 'Official alert'}</b>
                      <Tag text={alert.severity || 'Unknown'} />
                    </div>
                    <p style={{ marginTop: 6 }}>{alert.instruction || alert.description || alert.headline || 'No additional instruction provided.'}</p>
                    <span className="mute">
                      Sent {alert.sent_at || 'time unknown'} · Expires {alert.expires_at || 'unknown'}
                    </span>
                    {alert.source_url && <p style={{ marginTop: 6 }}><a href={alert.source_url} target="_blank" rel="noreferrer">View official source</a></p>}
                  </Card>
                ))}
                {!official.length && <div className="card mute">No official alerts were returned by the current feed.</div>}

                <h3 style={{ marginTop: 12 }}>Contextual monitoring observations</h3>
                <p className="mute">NASA entries are observations, not official public warnings.</p>
                {observations.map((event) => (
                  <Card key={`${event.source || 'nasa'}-${event.id}`}>
                    <b>{event.title || 'Observation'}</b>
                    <p className="mute" style={{ marginTop: 4 }}>
                      {event.hazard || 'Hazard unknown'} · {event.observed_at || 'Observation time unknown'}
                    </p>
                    {event.source_url && <a href={event.source_url} target="_blank" rel="noreferrer">View observation source</a>}
                  </Card>
                ))}
                {!observations.length && <div className="card mute">No recent NASA observations were returned.</div>}
                <p className="mute" style={{ marginTop: 8 }}>
                  Feed updated: {feed?.updated_at || 'time not provided'}
                  {feed?.stale ? ' · this feed may be out of date' : ''}
                </p>
              </>
            );
          }}
        </Async>
      </section>
    </>
  );
}

export function Donations() {
  const { user, toast } = useContext(Ctx);
  const state = useLoad(async () => {
    const [donationsResult, ngosResult] = await Promise.allSettled([
      api('/advanced/donations'),
      api('/advanced/ngos'),
    ]);
    return {
      donations: donationsResult.status === 'fulfilled' && Array.isArray(donationsResult.value)
        ? donationsResult.value
        : [],
      ngos: ngosResult.status === 'fulfilled' && Array.isArray(ngosResult.value)
        ? ngosResult.value
        : [],
      donationsError: donationsResult.status === 'rejected'
        ? donationsResult.reason.message
        : donationsResult.status === 'fulfilled' && !Array.isArray(donationsResult.value)
          ? 'Unexpected response from the donations service.'
          : '',
      ngosError: ngosResult.status === 'rejected'
        ? ngosResult.reason.message
        : ngosResult.status === 'fulfilled' && !Array.isArray(ngosResult.value)
          ? 'Unexpected response from the NGO directory.'
          : '',
    };
  });
  const [form, setForm] = useState({});

  async function submit(event) {
    event.preventDefault();
    try {
      await api('/advanced/donations', 'POST', {
        ...form,
        ngo_id: Number(form.ngo_id),
        quantity: Number(form.quantity),
      });
      setForm({});
      toast('Donation pledged');
      state.reload();
    } catch (error) {
      toast(error.message);
    }
  }

  async function updateStatus(id, status) {
    try {
      await api(`/advanced/donations/${id}/status`, 'PATCH', { status });
      state.reload();
    } catch (error) {
      toast(error.message);
    }
  }

  return (
    <>
      <h3>Resource donations</h3>
      {user?.role === 'user' && (
        <form className="card" onSubmit={submit}>
          <h3>Pledge a resource</h3>
          {state.data?.ngosError && (
            <div className="alert" role="status">
              Could not load the NGO list: {state.data.ngosError}{' '}
              <button className="btn sm gray" onClick={state.reload}>Retry</button>
            </div>
          )}
          <label>NGO
            <select required value={form.ngo_id || ''} disabled={state.loading || Boolean(state.data?.ngosError)} onChange={(event) => setForm({ ...form, ngo_id: event.target.value })}>
              <option value="">Select an NGO</option>
              {(state.data?.ngos || []).map((ngo) => (
                <option key={ngo.id} value={ngo.id}>{ngo.name} — {ngo.region}</option>
              ))}
            </select>
          </label>
          <label>Resource<input required value={form.item || ''} onChange={(event) => setForm({ ...form, item: event.target.value })} /></label>
          <label>Quantity<input required type="number" min="1" value={form.quantity || ''} onChange={(event) => setForm({ ...form, quantity: event.target.value })} /></label>
          <label>Note<input value={form.note || ''} onChange={(event) => setForm({ ...form, note: event.target.value })} /></label>
          <button className="btn" disabled={state.loading || Boolean(state.data?.ngosError)}>Pledge donation</button>
        </form>
      )}
      <Async state={state}>
        {(data) => data.donationsError
          ? (
            <div className="alert" role="status">
              Could not load donation records: {data.donationsError}{' '}
              <button className="btn sm gray" onClick={state.reload}>Retry</button>
            </div>
          )
          : data.donations.length
          ? data.donations.map((row) => (
              <Card key={row.id}>
                <div className="row">
                  <b>{row.data?.item || 'Resource'} × {row.data?.quantity ?? '—'}</b>
                  <Tag text={row.status || 'Unknown'} />
                </div>
                {row.data?.note && <p className="mute" style={{ marginTop: 4 }}>{row.data.note}</p>}
                {user?.role === 'ngo' && row.status === 'pledged' && (
                  <div className="row" style={{ marginTop: 8 }}>
                    <button className="btn sm" onClick={() => updateStatus(row.id, 'accepted')}>Accept</button>
                    <button className="btn sm gray" onClick={() => updateStatus(row.id, 'rejected')}>Decline</button>
                  </div>
                )}
                {user?.role === 'ngo' && row.status === 'accepted' && (
                  <button className="btn sm" style={{ marginTop: 8 }} onClick={() => updateStatus(row.id, 'received')}>Mark received</button>
                )}
              </Card>
            ))
          : <div className="card mute">No donation records are available.</div>}
      </Async>
    </>
  );
}

export function AdminResources() {
  const state = useLoad(() => Promise.all([
    api('/advanced/ngos'),
    api('/advanced/vehicles'),
  ]));

  return (
    <>
      <h3>NGO &amp; resource directory</h3>
      <p className="mute">Current NGO records and the resource availability returned by the service.</p>
      <Async state={state}>
        {([ngoResult, vehicleResult]) => {
          const rows = Array.isArray(ngoResult) ? ngoResult : [];
          const vehicles = Array.isArray(vehicleResult) ? vehicleResult : [];
          const regions = new Set(rows.map((ngo) => ngo.region).filter(Boolean));
          return (
            <>
              <div className="grid">
                <Stat label="NGOs listed" value={rows.length} />
                <Stat label="Regions represented" value={regions.size} />
              </div>
              {rows.map((ngo) => (
                <Card key={ngo.id}>
                  <div className="row">
                    <h3>{ngo.name || ngo.org_name || 'NGO'}</h3>
                    <span className="mute">
                      {isPlaceLabelUsable(ngo.region)
                        ? ngo.region
                        : ngo.lat != null && ngo.lon != null
                          ? <PlaceName
                              latitude={ngo.lat}
                              longitude={ngo.lon}
                              locationName={ngo.location_name}
                            />
                          : 'Region not provided'}
                    </span>
                  </div>
                  {ngo.phone && <p className="mute" style={{ marginTop: 4 }}>Contact: {ngo.phone}</p>}
                  {ngo.stock && Object.keys(ngo.stock).length > 0 && (
                    <p className="mute" style={{ marginTop: 6 }}>
                      Available resources: {Object.entries(ngo.stock).map(([name, amount]) => `${LBL(name)} ${amount}`).join(' · ')}
                    </p>
                  )}
                  {ngo.lat != null && ngo.lon != null && (
                    <p className="mute" style={{ marginTop: 4 }}>
                      Base location:{' '}
                      {isPlaceLabelUsable(ngo.region)
                        ? ngo.region
                        : <PlaceName
                            latitude={ngo.lat}
                            longitude={ngo.lon}
                            locationName={ngo.location_name}
                          />}
                    </p>
                  )}
                </Card>
              ))}
              {!rows.length && <div className="card mute">No NGO records are available.</div>}
              <h3 style={{ marginTop: 12 }}>Registered vehicles</h3>
              {vehicles.map((vehicle) => (
                <Card key={vehicle.id}>
                  <div className="row">
                    <b>{LBL(vehicle.data?.type || 'vehicle')} · {vehicle.data?.quantity ?? '—'}</b>
                    <span className="mute">{vehicle.status || 'Status unknown'}</span>
                  </div>
                  {vehicle.data?.service_area && <p className="mute" style={{ marginTop: 4 }}>{vehicle.data.service_area}</p>}
                </Card>
              ))}
              {!vehicles.length && <div className="card mute">No registered vehicles are available.</div>}
            </>
          );
        }}
      </Async>
    </>
  );
}

const DATA_TABS = ['Assessments', 'Risk areas', 'Hospitals', 'Verified totals'];

export function AdminDataSources() {
  const { loc, toast, user } = useContext(Ctx);
  const [tab, setTab] = useState(DATA_TABS[0]);
  const [form, setForm] = useState({});
  const state = useLoad(() => {
    if (tab === 'Assessments') return api('/advanced/impact-assessments');
    if (tab === 'Risk areas') return api('/advanced/risk-regions');
    if (tab === 'Hospitals') {
      return loc?.lat != null
        ? api(`/advanced/hospitals?latitude=${loc.lat}&longitude=${loc.lon}&km=50`)
        : Promise.resolve([]);
    }
    return api('/advanced/insights');
  }, [tab, loc?.lat, loc?.lon]);

  const field = (name, label, type = 'text', required = true) => (
    <label key={name}>{label}
      <input
        type={type}
        value={form[name] || ''}
        required={required}
        onChange={(event) => setForm((current) => ({ ...current, [name]: event.target.value }))}
      />
    </label>
  );

  async function submit(event) {
    event.preventDefault();
    try {
      if (tab === 'Hospitals') {
        if (!hasValidCoordinates(form.latitude, form.longitude)) {
          throw new Error('Search for the hospital location before saving.');
        }
        await api('/advanced/hospitals', 'POST', {
          ...form,
          latitude: Number(form.latitude),
          longitude: Number(form.longitude),
        });
      } else if (tab === 'Risk areas') {
        await api('/advanced/risk-regions', 'POST', {
          ...form,
          geojson: JSON.parse(form.geojson),
        });
      } else if (tab === 'Assessments') {
        const numericFields = [
          'deaths', 'injured', 'missing', 'displaced', 'people_affected',
          'homes_damaged', 'homes_destroyed', 'roads_damaged', 'estimated_loss_inr',
        ];
        const payload = { ...form, incident_id: Number(form.incident_id) };
        numericFields.forEach((name) => {
          if (form[name] !== undefined && form[name] !== '') payload[name] = Number(form[name]);
        });
        await api('/advanced/impact-assessments', 'POST', payload);
      }
      setForm({});
      toast('Saved');
      state.reload();
    } catch (error) {
      toast(error.message);
    }
  }

  return (
    <>
      <p className="mute">Review sourced assessments and reference layers. Historical risk areas are not live danger indicators.</p>
      <div className="tabs" role="tablist" aria-label="Data source categories">
        {DATA_TABS.map((name) => (
          <button type="button" role="tab" aria-selected={tab === name} key={name} className={tab === name ? 'on' : ''} onClick={() => setTab(name)}>
            {name}
          </button>
        ))}
      </div>

      {user?.role === 'admin' && tab === 'Hospitals' && (
        <form className="card" onSubmit={submit}>
          <h3>Add hospital listing</h3>
          {field('name', 'Hospital name')}
          <LocationField
            label="Hospital location"
            latitude={form.latitude}
            longitude={form.longitude}
            required
            onChange={({ latitude, longitude, placeName }) => setForm((current) => ({
              ...current,
              latitude,
              longitude,
              location_name: placeName,
            }))}
          />
          {field('address', 'Address')}
          {field('phone', 'Phone', 'tel', false)}
          {field('emergency_services', 'Emergency services', 'text', false)}
          <button className="btn">Save hospital</button>
        </form>
      )}

      {user?.role === 'admin' && tab === 'Risk areas' && (
        <form className="card" onSubmit={submit}>
          <h3>Add historical risk area</h3>
          {field('region', 'Region')}
          {field('hazard_type', 'Hazard type')}
          <label>Risk level
            <select required value={form.risk_level || ''} onChange={(event) => setForm({ ...form, risk_level: event.target.value })}>
              <option value="">Choose</option><option value="high">High</option>
              <option value="medium">Moderate</option><option value="low">Lower recorded</option>
            </select>
          </label>
          {field('source_url', 'Source URL')}
          <label>GeoJSON<textarea required value={form.geojson || ''} onChange={(event) => setForm({ ...form, geojson: event.target.value })} /></label>
          <button className="btn">Save risk area</button>
        </form>
      )}

      {user?.role === 'admin' && tab === 'Assessments' && (
        <form className="card" onSubmit={submit}>
          <h3>Record sourced impact assessment</h3>
          {field('incident_id', 'Incident ID', 'number')}
          {['deaths', 'injured', 'missing', 'displaced', 'people_affected', 'homes_damaged', 'homes_destroyed', 'roads_damaged', 'estimated_loss_inr']
            .map((name) => field(name, name.replaceAll('_', ' '), 'number', false))}
          {field('affected_services', 'Affected services', 'text', false)}
          {field('response_measures', 'Measures taken', 'text', false)}
          {field('recommended_measures', 'Recommended measures', 'text', false)}
          {field('source_name', 'Source organization')}
          {field('source_url', 'Source URL')}
          <button className="btn">Save assessment</button>
        </form>
      )}

      <Async state={state}>
        {(data) => {
          if (tab === 'Verified totals') {
            const totals = data?.verified_totals || {};
            return (
              <>
                <div className="grid">
                  <Stat label="Verified impact reports" value={data?.verified_impact_reports ?? 0} />
                  <Stat label="Pending review" value={data?.pending_impact_reports ?? 0} />
                </div>
                <Card>
                  <h3>Verified totals</h3>
                  {Object.entries(totals).length
                    ? Object.entries(totals).map(([name, value]) => (
                        <div className="row" key={name} style={{ borderTop: '1px solid var(--line)', padding: '7px 0' }}>
                          <span>{LBL(name)}</span><b>{value}</b>
                        </div>
                      ))
                    : <p className="mute">No verified totals were returned.</p>}
                  <p className="mute" style={{ marginTop: 8 }}>Totals use verified incident assessments, not training predictions.</p>
                </Card>
              </>
            );
          }
          const rows = Array.isArray(data) ? data : [];
          return rows.length
            ? rows.map((row) => (
                <Card key={row.id}>
                  {tab === 'Assessments' && (
                    <>
                      <div className="row"><b>Incident {row.incident_id}</b><Tag text={row.status || 'Unknown'} /></div>
                      <p className="mute" style={{ marginTop: 4 }}>
                        Source: {row.data?.source_name || 'Not provided'}
                        {row.data?.source_url ? <> · <a href={row.data.source_url} target="_blank" rel="noreferrer">Source link</a></> : ''}
                      </p>
                      {row.data?.people_affected != null && <p className="mute">People affected: {row.data.people_affected}</p>}
                    </>
                  )}
                  {tab === 'Risk areas' && (
                    <>
                      <div className="row"><b>{row.region || 'Unnamed region'}</b><Tag text={row.status || row.data?.risk_level || 'Unknown'} /></div>
                      <p className="mute" style={{ marginTop: 4 }}>{row.data?.hazard_type || 'Hazard type not provided'}</p>
                      {row.data?.source_url && <a href={row.data.source_url} target="_blank" rel="noreferrer">View source</a>}
                    </>
                  )}
                  {tab === 'Hospitals' && (
                    <>
                      <b>{row.region || row.data?.name || 'Hospital listing'}</b>
                      <p className="mute" style={{ marginTop: 4 }}>
                        {row.data?.address
                          || (row.latitude != null && row.longitude != null
                            ? <PlaceName
                                latitude={row.latitude}
                                longitude={row.longitude}
                                locationName={row.location_name}
                              />
                            : 'Address not provided')}
                      </p>
                      {row.data?.phone && <p><a href={`tel:${row.data.phone}`}>{row.data.phone}</a></p>}
                    </>
                  )}
                </Card>
              ))
            : <div className="card mute">No records are available for this section.</div>;
        }}
      </Async>
    </>
  );
}

export function MediaReview() {
  const { toast } = useContext(Ctx);
  const [incidentId, setIncidentId] = useState('');
  const [mediaRows, setMediaRows] = useState([]);
  const [file, setFile] = useState(null);
  const [preview, setPreview] = useState('');
  const [previewMime, setPreviewMime] = useState('');
  const [loading, setLoading] = useState(false);

  useEffect(() => () => {
    if (preview) URL.revokeObjectURL(preview);
  }, [preview]);

  async function loadEvidence() {
    if (!incidentId) return toast('Enter an incident ID');
    setLoading(true);
    try {
      const rows = await api(`/advanced/incidents/${incidentId}/media`);
      setMediaRows(Array.isArray(rows) ? rows : []);
    } catch (error) {
      toast(error.message);
    } finally {
      setLoading(false);
    }
  }

  async function uploadEvidence(event) {
    event.preventDefault();
    if (!file || !incidentId) return toast('Choose a file and incident ID');
    try {
      const body = new FormData();
      body.append('file', file);
      const result = await apiMultipart(`/advanced/incidents/${incidentId}/media`, body);
      setMediaRows((current) => [result, ...current]);
      setFile(null);
      toast(`Media review: ${result.status}`);
    } catch (error) {
      toast(error.message);
    }
  }

  async function openEvidence(id) {
    try {
      const response = await fetch(apiUrl(`/api/advanced/media/${id}/file`), {
        headers: { Authorization: `Bearer ${getToken()}` },
      });
      if (!response.ok) throw new Error('Could not open evidence');
      const blob = await response.blob();
      setPreview((current) => {
        if (current) URL.revokeObjectURL(current);
        return URL.createObjectURL(blob);
      });
      setPreviewMime(blob.type);
    } catch (error) {
      toast(error.message);
    }
  }

  return (
    <>
      <h3>Incident media review</h3>
      <p className="mute">AI review is a signal only. A person must review evidence before acting on it.</p>
      <form className="card" onSubmit={uploadEvidence}>
        <label>Incident ID
          <input type="number" value={incidentId} onChange={(event) => setIncidentId(event.target.value)} required />
        </label>
        <label>Photo or video evidence
          <input type="file" accept="image/*,video/*" required onChange={(event) => setFile(event.target.files?.[0] || null)} />
        </label>
        {file && <p className="mute">{file.name} · {(file.size / (1024 * 1024)).toFixed(1)} MB</p>}
        <div className="row" style={{ marginTop: 8 }}>
          <button className="btn" disabled={!file}>Upload evidence</button>
          <button type="button" className="btn gray" onClick={loadEvidence} disabled={loading || !incidentId}>
            {loading ? 'Loading…' : 'Load incident media'}
          </button>
        </div>
      </form>
      {mediaRows.map((row) => (
        <Card key={row.id}>
          <div className="row"><b>{row.status || 'Review pending'}</b><span className="mute">SHA-256 {row.data?.sha256 || 'not provided'}</span></div>
          {row.data?.analysis?.reason && <p className="mute" style={{ marginTop: 5 }}>{row.data.analysis.reason}</p>}
          <button className="btn sm" style={{ marginTop: 8 }} onClick={() => openEvidence(row.id)}>Review original</button>
        </Card>
      ))}
      {!mediaRows.length && <div className="card mute">Enter an incident ID and load its media to review existing evidence.</div>}
      {preview && (previewMime.startsWith('video/')
        ? <video src={preview} controls style={{ maxWidth: '100%' }} />
        : <img src={preview} alt="Incident evidence preview" style={{ maxWidth: '100%' }} />)}
    </>
  );
}
