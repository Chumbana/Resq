import { useContext, useEffect, useState } from 'react';
import { api, apiMultipart, apiUrl, getToken } from '../api';
import { Ctx } from '../ctx';
import LocationField, { hasValidCoordinates } from '../LocationName';

const tabs = ['Alerts', 'Vehicles', 'Donations', 'Hospitals', 'Impacts', 'Risk', 'Insights', 'Evidence'];

export default function AdvanceHub() {
  const { user, loc, toast } = useContext(Ctx);
  const [tab, setTab] = useState('Alerts');
  const [rows, setRows] = useState([]);
  const [feed, setFeed] = useState({});
  const [ngos, setNgos] = useState([]);
  const [form, setForm] = useState({});
  const [incidentId, setIncidentId] = useState('');
  const [mediaRows, setMediaRows] = useState([]);
  const [file, setFile] = useState(null);
  const [preview, setPreview] = useState('');
  const [previewMime, setPreviewMime] = useState('');

  async function load() {
    try {
      if (tab === 'Alerts') setFeed(await api('/advanced/alerts'));
      if (tab === 'Vehicles') setRows(await api('/advanced/vehicles'));
      if (tab === 'Donations') {
        const [donations, ngoList] = await Promise.all([
          api('/advanced/donations'), api('/advanced/ngos'),
        ]);
        setRows(donations);
        setNgos(ngoList);
      }
      if (tab === 'Hospitals' && loc?.lat != null) {
        setRows(await api(`/advanced/hospitals?latitude=${loc.lat}&longitude=${loc.lon}&km=50`));
      }
      if (tab === 'Impacts') setRows(await api('/advanced/impact-assessments'));
      if (tab === 'Risk') setRows(await api('/advanced/risk-regions'));
      if (tab === 'Insights') setFeed(await api('/advanced/insights'));
      if (tab === 'Evidence' && incidentId) {
        setMediaRows(await api(`/advanced/incidents/${incidentId}/media`));
      }
    } catch (error) {
      toast(error.message);
    }
  }

  useEffect(() => { load(); }, [tab, loc?.lat, loc?.lon]);

  const field = (name, label, type = 'text', required = true) => (
    <label key={name}>
      {label}
      <input
        type={type}
        value={form[name] || ''}
        required={required}
        onChange={(event) => setForm({ ...form, [name]: event.target.value })}
      />
    </label>
  );

  async function submit(event) {
    event.preventDefault();
    try {
      if (tab === 'Vehicles') {
        if (!hasValidCoordinates(form.latitude, form.longitude)) {
          throw new Error('Search for the vehicle base location before saving.');
        }
        await api('/advanced/vehicles', 'POST', {
          ...form, quantity: Number(form.quantity),
          latitude: Number(form.latitude), longitude: Number(form.longitude),
        });
      } else if (tab === 'Donations') {
        await api('/advanced/donations', 'POST', {
          ...form, ngo_id: Number(form.ngo_id), quantity: Number(form.quantity),
        });
      } else if (tab === 'Hospitals') {
        if (!hasValidCoordinates(form.latitude, form.longitude)) {
          throw new Error('Search for the hospital location before saving.');
        }
        await api('/advanced/hospitals', 'POST', {
          ...form, latitude: Number(form.latitude), longitude: Number(form.longitude),
        });
      } else if (tab === 'Risk') {
        await api('/advanced/risk-regions', 'POST', {
          ...form, geojson: JSON.parse(form.geojson),
        });
      } else if (tab === 'Impacts') {
        await api('/advanced/impact-assessments', 'POST', {
          ...form, incident_id: Number(form.incident_id),
        });
      }
      setForm({});
      toast('Saved');
      await load();
    } catch (error) {
      toast(error.message);
    }
  }

  async function uploadEvidence(event) {
    event.preventDefault();
    if (!file || !incidentId) return toast('Choose a file and incident ID');
    try {
      const body = new FormData();
      body.append('file', file);
      const result = await apiMultipart(`/advanced/incidents/${incidentId}/media`, body);
      setMediaRows([result, ...mediaRows]);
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
      if (preview) URL.revokeObjectURL(preview);
      setPreview(URL.createObjectURL(blob));
      setPreviewMime(blob.type);
    } catch (error) {
      toast(error.message);
    }
  }

  async function donationStatus(id, status) {
    try {
      await api(`/advanced/donations/${id}/status`, 'PATCH', { status });
      await load();
    } catch (error) {
      toast(error.message);
    }
  }

  return (
    <section className="card">
      <h2>Disaster response</h2>
      <div className="tabs">
        {tabs.map((name) => (
          <button key={name} className={tab === name ? 'on' : ''} onClick={() => setTab(name)}>
            {name}
          </button>
        ))}
      </div>

      {tab === 'Alerts' && <>
        <p className="mute">Sachet provides official alerts. NASA entries are observations.</p>
        <h3>Sachet alerts</h3>
        {(feed.official_sachet_alerts || []).map((alert, i) => (
          <article className="card" key={alert.id || i}>
            <b>{alert.event || alert.headline || 'Official alert'}</b>
            <p>{alert.instruction || alert.description}</p>
            <small>{alert.severity} · expires {alert.expires_at}</small>
          </article>
        ))}
        <h3>NASA observations</h3>
        {(feed.nasa_observations || []).map((event) => (
          <article className="card" key={event.id}>
            <b>{event.title}</b>
            <p>{event.hazard} · {event.observed_at}</p>
            {event.source_url && <a href={event.source_url} target="_blank" rel="noreferrer">Source</a>}
          </article>
        ))}
      </>}

      {tab === 'Vehicles' && <>
        {user.role === 'ngo' && <form onSubmit={submit}>
          <h3>Register vehicles</h3>
          <label>Type
            <select value={form.type || 'ambulance'}
              onChange={(e) => setForm({ ...form, type: e.target.value })}>
              <option value="ambulance">Ambulance</option>
              <option value="fire_truck">Fire truck</option>
            </select>
          </label>
          {field('quantity', 'Quantity', 'number')}
          <LocationField
            label="Vehicle base location"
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
          {field('service_area', 'Service area', 'text', false)}
          <button className="btn">Save vehicles</button>
        </form>}
        {rows.map((row) => <article className="card" key={row.id}>
          {row.data?.type} · {row.data?.quantity} · {row.status}
        </article>)}
      </>}

      {tab === 'Donations' && <>
        {user.role === 'user' && <form onSubmit={submit}>
          <h3>Pledge a resource</h3>
          <label>NGO
            <select required value={form.ngo_id || ''}
              onChange={(e) => setForm({ ...form, ngo_id: e.target.value })}>
              <option value="">Select an NGO</option>
              {ngos.map((ngo) => <option key={ngo.id} value={ngo.id}>{ngo.name} — {ngo.region}</option>)}
            </select>
          </label>
          {field('item', 'Resource')}
          {field('quantity', 'Quantity', 'number')}
          {field('note', 'Note', 'text', false)}
          <button className="btn">Pledge donation</button>
        </form>}
        {rows.map((row) => <article className="card" key={row.id}>
          <b>{row.data?.item} × {row.data?.quantity}</b>
          <p>{row.status}</p>
          {user.role === 'ngo' && row.status === 'pledged' && <>
            <button className="btn sm" onClick={() => donationStatus(row.id, 'accepted')}>Accept</button>
            <button className="btn sm gray" onClick={() => donationStatus(row.id, 'rejected')}>Decline</button>
          </>}
          {user.role === 'ngo' && row.status === 'accepted' &&
            <button className="btn sm" onClick={() => donationStatus(row.id, 'received')}>Mark received</button>}
        </article>)}
      </>}

      {tab === 'Hospitals' && <>
        {user.role === 'admin' && <form onSubmit={submit}>
          <h3>Add hospital</h3>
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
        </form>}
        {rows.map((row) => <article className="card" key={row.id}>
          <b>{row.region}</b><p>{row.data?.address}</p>
          {row.data?.phone && <a href={`tel:${row.data.phone}`}>Call</a>}
        </article>)}
      </>}

      {tab === 'Impacts' && <>
        {user.role === 'admin' && <form onSubmit={submit}>
          <h3>Record sourced impact assessment</h3>
          {field('incident_id', 'Incident ID', 'number')}
          {['deaths', 'injured', 'missing', 'displaced', 'people_affected',
            'homes_damaged', 'homes_destroyed', 'roads_damaged', 'estimated_loss_inr']
            .map((name) => field(name, name.replaceAll('_', ' '), 'number', false))}
          {field('affected_services', 'Affected services', 'text', false)}
          {field('response_measures', 'Measures taken', 'text', false)}
          {field('recommended_measures', 'Recommended measures', 'text', false)}
          {field('source_name', 'Source organization')}
          {field('source_url', 'Source URL')}
          <button className="btn">Save assessment</button>
        </form>}
        {rows.map((row) => <article className="card" key={row.id}>
          Incident {row.incident_id} · {row.status} · {JSON.stringify(row.data)}
        </article>)}
      </>}

      {tab === 'Risk' && <>
        {user.role === 'admin' && <form onSubmit={submit}>
          <h3>Add historical risk region</h3>
          {field('region', 'Region')}
          {field('hazard_type', 'Hazard type')}
          <label>Risk level
            <select required value={form.risk_level || ''}
              onChange={(e) => setForm({ ...form, risk_level: e.target.value })}>
              <option value="">Choose</option><option value="high">High</option>
              <option value="medium">Moderate</option><option value="low">Lower recorded</option>
            </select>
          </label>
          {field('source_url', 'Source URL')}
          <label>GeoJSON<textarea required value={form.geojson || ''}
            onChange={(e) => setForm({ ...form, geojson: e.target.value })} /></label>
          <button className="btn">Save risk area</button>
        </form>}
        {rows.map((row) => <p key={row.id}>{row.region} · {row.status}</p>)}
      </>}

      {tab === 'Insights' && <>
        <p>Verified reports: {feed.verified_impact_reports ?? 0}</p>
        <p>Pending review: {feed.pending_impact_reports ?? 0}</p>
        <pre>{JSON.stringify(feed.verified_totals || {}, null, 2)}</pre>
        <p className="mute">Totals use verified incident assessments, not training predictions.</p>
      </>}

      {tab === 'Evidence' && <>
        <h3>Photo/video evidence</h3>
        <p className="mute">AI review is only a signal. A person must review the evidence.</p>
        <form onSubmit={uploadEvidence}>
          <label>Incident ID<input type="number" value={incidentId}
            onChange={(e) => setIncidentId(e.target.value)} required /></label>
          <input type="file" accept="image/*,video/*" required
            onChange={(e) => setFile(e.target.files?.[0] || null)} />
          <button className="btn">Upload private evidence</button>
        </form>
        <button className="btn gray" onClick={load}>Load evidence for incident</button>
        {mediaRows.map((row) => <article className="card" key={row.id}>
          <b>{row.status}</b> · SHA-256 {row.data?.sha256}
          <p>{row.data?.analysis?.reason}</p>
          <button className="btn sm" onClick={() => openEvidence(row.id)}>Review original</button>
        </article>)}
        {preview && (previewMime.startsWith('video/')
          ? <video src={preview} controls style={{ maxWidth: '100%' }} />
          : <img src={preview} alt="Evidence preview" style={{ maxWidth: '100%' }} />)}
      </>}
    </section>
  );
}
