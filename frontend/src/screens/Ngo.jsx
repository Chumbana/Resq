import { useContext, useEffect, useRef, useState } from 'react';
import L from 'leaflet';
import 'leaflet/dist/leaflet.css';
import { api, DEMO_MODE } from '../api';
import { Ctx } from '../ctx';
import LocationPicker from '../LocationPicker';
import LocationField, { hasValidCoordinates, PlaceName } from '../LocationName';
import { useLoad } from '../useLoad';
import { Async, Card, Tag } from '../ui';
import { LBL, plan } from '../helpers';
import HomeSachetAlerts from './HomeSachetAlerts';

const NEXT = {
  assigned: [['accepted', 'Accept'], ['declined', 'Decline']],
  accepted: [['en_route', 'Start – En route']],
  en_route: [['completed', 'Mark completed']],
};

const SAMPLE_TASKS = [
  {
    id: 'sample-flood',
    status: 'assigned',
    distance_km: 8.4,
    eta_hours: 0.6,
    plan: { water_kits: 35, food_kits: 35, medical_kits: 12 },
    incident: {
      title: 'Urban flooding — Salt Lake Sector V',
      severity: 'Critical',
      area: 'Salt Lake, Kolkata',
      description: 'Floodwater is blocking ground-floor homes; several residents need evacuation support.',
      people_affected: 140,
      road_blocked: true,
      lat: 22.586,
      lon: 88.417,
    },
    ngo_lat: 22.58,
    ngo_lon: 88.37,
  },
  {
    id: 'sample-cyclone',
    status: 'assigned',
    distance_km: 24.1,
    eta_hours: 1.3,
    plan: { water_kits: 20, food_kits: 30, clothing_kits: 20 },
    incident: {
      title: 'Cyclone evacuation — Coastal Ward',
      severity: 'High',
      area: 'Coastal Region',
      description: 'Families need transport and essential supplies before severe winds arrive.',
      people_affected: 86,
      road_blocked: false,
      lat: 22.54,
      lon: 88.29,
    },
    ngo_lat: 22.58,
    ngo_lon: 88.37,
  },
  {
    id: 'sample-landslide',
    status: 'assigned',
    distance_km: 17.6,
    eta_hours: 1.1,
    plan: { medical_kits: 18, food_kits: 12, ambulances: 2 },
    incident: {
      title: 'Landslide response — Hill District',
      severity: 'Critical',
      area: 'Hill District',
      description: 'A road is blocked and residents may be trapped; medical assessment is required.',
      people_affected: 32,
      road_blocked: true,
      lat: 22.65,
      lon: 88.45,
    },
    ngo_lat: 22.58,
    ngo_lon: 88.37,
  },
  {
    id: 'sample-fire',
    status: 'assigned',
    distance_km: 5.2,
    eta_hours: 0.4,
    plan: { medical_kits: 10, water_kits: 15, ambulances: 1 },
    incident: {
      title: 'Market fire — Central District',
      severity: 'High',
      area: 'Central District',
      description: 'Smoke exposure and minor injuries reported near the affected market.',
      people_affected: 54,
      road_blocked: false,
      lat: 22.57,
      lon: 88.36,
    },
    ngo_lat: 22.58,
    ngo_lon: 88.37,
  },
];

function TaskRoute({ task, demo = false }) {
  const { toast } = useContext(Ctx);
  const mapElement = useRef(null);
  const [route, setRoute] = useState(null);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState('');
  const origin = [task.ngo_lat, task.ngo_lon];
  const destination = [task.incident.lat, task.incident.lon];
  const hasCoordinates = origin.every(Number.isFinite) && destination.every(Number.isFinite);

  useEffect(() => {
    if (!route || !mapElement.current) return undefined;
    const map = L.map(mapElement.current).setView(origin, 12);
    L.tileLayer('https://tile.openstreetmap.org/{z}/{x}/{y}.png', {
      maxZoom: 18,
      attribution: '&copy; OpenStreetMap contributors',
    }).addTo(map);
    const line = L.polyline(route.coordinates, { color: '#17a08c', weight: 5 }).addTo(map);
    L.circleMarker(origin, { radius: 7, color: '#fff', weight: 2, fillColor: '#2f80ed', fillOpacity: 1 })
      .bindPopup('NGO base').addTo(map);
    L.circleMarker(destination, { radius: 7, color: '#fff', weight: 2, fillColor: '#e5484d', fillOpacity: 1 })
      .bindPopup('Reported incident').addTo(map);
    map.fitBounds(line.getBounds(), { padding: [24, 24] });
    return () => map.remove();
  }, [route, task.ngo_lat, task.ngo_lon, task.incident.lat, task.incident.lon]);

  async function showRoute() {
    if (!hasCoordinates) {
      setError('The NGO base or incident location is missing. Update the location before routing.');
      return;
    }
    setLoading(true);
    setError('');
    try {
      if (demo && DEMO_MODE) {
        setRoute({
          coordinates: [origin, [(origin[0] + destination[0]) / 2, (origin[1] + destination[1]) / 2], destination],
          distance_km: '—',
          duration_min: '—',
          safety_note: 'Simulated test path only. Connect the backend for a real road route.',
          reported_hazards: [],
        });
      } else {
        const options = await api(`/route?from_lat=${origin[0]}&from_lon=${origin[1]}&to_lat=${destination[0]}&to_lon=${destination[1]}&profile=driving`);
        if (!options.safer || !Array.isArray(options.safer.coordinates) || !options.safer.coordinates.length) {
          throw new Error('A safe-route option could not be calculated for this incident.');
        }
        setRoute(options.safer);
      }
    } catch (err) {
      setError(err.message);
      toast(err.message);
    } finally {
      setLoading(false);
    }
  }

  function startNavigation() {
    const params = new URLSearchParams({
      api: '1',
      origin: `${origin[0]},${origin[1]}`,
      destination: `${destination[0]},${destination[1]}`,
      travelmode: 'driving',
      dir_action: 'navigate',
    });
    window.open(`https://www.google.com/maps/dir/?${params.toString()}`, '_blank', 'noopener,noreferrer');
  }

  return (
    <div style={{ marginTop: 8 }}>
      <button className="btn sm gray" onClick={showRoute} disabled={loading || !hasCoordinates}>
        {loading ? 'Calculating route…' : route ? 'Refresh route' : demo ? 'Show sample route' : 'Show route'}
      </button>
      {!hasCoordinates && <span className="mute" style={{ marginLeft: 8 }}>Location coordinates are unavailable.</span>}
      {error && <div className="alert" role="status" style={{ marginTop: 8 }}>{error}</div>}
      {route && (
        <div style={{ marginTop: 8 }}>
          <div ref={mapElement} aria-label="Map showing the safer route from NGO base to incident"
            style={{ height: 190, borderRadius: 10, border: '1px solid var(--line)' }} />
          <p className="mute" style={{ margin: '6px 0' }}>
            {demo && DEMO_MODE ? 'Simulated test route' : 'Safer driving route'} · {route.distance_km} km · {route.duration_min} min. {route.safety_note}
          </p>
          {route.reported_hazards?.length > 0 && (
            <div className="alert">
              Reported hazards on this route: {route.reported_hazards.map((hazard) => `${hazard.description} (${hazard.source})`).join('; ')}
            </div>
          )}
          <button className="btn sm" style={{ marginTop: 6 }} onClick={startNavigation}>
            ▶ {demo ? 'Start sample navigation' : 'Start navigation'}
          </button>
          <p className="mute" style={{ margin: '6px 0' }}>
            Navigation opens Google Maps from your NGO base to the incident. Routes use reported hazards and are not a real-time safety guarantee.
          </p>
        </div>
      )}
    </div>
  );
}

function TaskCard({ t, reload, demo = false, demoStatus, onDemoStatus }) {
  const { toast } = useContext(Ctx);
  const status = demo ? demoStatus : t.status;
  async function act(status) {
    if (demo) {
      onDemoStatus(t.id, status);
      toast('Sample task updated locally; no live report or inventory was changed.');
      return;
    }
    try { await api(`/tasks/${t.id}/status`, 'POST', { status }); toast('Task updated'); reload(); } catch (e) { toast(e.message); }
  }
  return (
    <Card>
      {demo && <div className="mute" style={{ marginBottom: 6 }}><b>TEST CASE · local only</b> · {t.incident.area}</div>}
      <div className="row">
        <div><h3>{t.incident.title}</h3><span className="mute">{t.distance_km} km · ETA {t.eta_hours} hrs</span></div>
        <Tag text={t.incident.severity} />
      </div>
      {demo && <p className="mute" style={{ margin: '6px 0' }}>{t.incident.description} · {t.incident.people_affected} people affected{t.incident.road_blocked ? ' · Road blocked' : ''}</p>}
      <div className="mute" style={{ margin: '6px 0' }}>Bring: {plan(t.plan)}<br />Status: <b>{LBL(status)}</b></div>
      <div className="row" style={{ justifyContent: 'flex-start' }}>
        {(NEXT[status] || []).map(([s, label]) => (
          <button key={s} className={`btn sm ${s === 'declined' ? 'out' : ''}`} onClick={() => act(s)}>{label}</button>
        ))}
      </div>
      {['accepted', 'en_route'].includes(status) && <TaskRoute task={t} demo={demo} />}
    </Card>
  );
}

function sampleTasksForStatuses(statuses, predicate) {
  return SAMPLE_TASKS.filter((task) => predicate(statuses[task.id] || task.status));
}

function SampleDisasterCases({ statuses, onStatusChange }) {
  const [show, setShow] = useState(false);
  return (
    <section style={{ marginTop: 18 }}>
      <div className="row">
        <h3>Disaster test cases</h3>
        <button className="btn sm gray" onClick={() => setShow((current) => !current)}>
          {show ? 'Hide test cases' : 'Show test cases'}
        </button>
      </div>
      {show && (
        <>
          <p className="mute">Practice accepting, starting, declining, and completing sample tasks. Status changes stay in this page and do not update live reports or inventory.</p>
          {SAMPLE_TASKS.map((task) => (
            <TaskCard key={task.id} t={task} demo demoStatus={statuses[task.id] || task.status} onDemoStatus={onStatusChange} />
          ))}
        </>
      )}
    </section>
  );
}

export function NgoHome() {
  const { go } = useContext(Ctx);
  const s = useLoad(() => Promise.all([api('/stats'), api('/tasks')]));
  return (
    <>
      <HomeSachetAlerts />
      <Async state={s}>
        {([st, tasks]) => (
          <>
          <LocationPicker />
          <div className="card" style={{ background: 'var(--n)', color: '#fff' }}>
            <div className="row" style={{ textAlign: 'center' }}>
              <div><b style={{ fontSize: 22 }}>{st.active_tasks}</b><br />Active Tasks</div>
              <div><b style={{ fontSize: 22 }}>{st.pending}</b><br />Pending</div>
              <div><b style={{ fontSize: 22 }}>{st.capacity == null ? '—' : `${st.capacity}%`}</b><br />Capacity used</div>
            </div>
          </div>
          <button className="btn gray" onClick={() => go('map')}>🗺️ Routes to reported incidents</button>
          <button className="btn gray" onClick={() => go('weather')}>🌦️ Five-day weather outlook</button>
          <h3>New requests for you</h3>
          {tasks.filter((t) => t.status === 'assigned').map((t) => <TaskCard key={t.id} t={t} reload={s.reload} />)}
          {!tasks.some((t) => t.status === 'assigned') && <div className="card mute">No new requests. 🎉</div>}
          <h3>Accepted and active incidents</h3>
          {tasks.filter((t) => ['accepted', 'en_route'].includes(t.status)).map((t) => (
            <TaskCard key={t.id} t={t} reload={s.reload} />
          ))}
          {!tasks.some((t) => ['accepted', 'en_route'].includes(t.status))
            && <div className="card mute">No accepted or active incidents.</div>}
          <h3>Completed incidents</h3>
          {tasks.filter((t) => t.status === 'completed').map((t) => <TaskCard key={t.id} t={t} reload={s.reload} />)}
          {!tasks.some((t) => t.status === 'completed') && <div className="card mute">No completed incidents yet.</div>}
          </>
        )}
      </Async>
    </>
  );
}

export function NgoTasks() {
  const [sampleStatuses, setSampleStatuses] = useState(() => Object.fromEntries(SAMPLE_TASKS.map((task) => [task.id, task.status])));
  const updateSampleStatus = (id, status) => setSampleStatuses((current) => ({ ...current, [id]: status }));
  const s = useLoad(() => api('/tasks'));
  return (
    <>
      <h3>All Tasks</h3>
      <Async state={s}>{(tasks) => (tasks.length ? tasks.map((t) => <TaskCard key={t.id} t={t} reload={s.reload} />) : <div className="card mute">No tasks yet.</div>)}</Async>
      <h3>Accepted and active incidents</h3>
      <Async state={s}>{(tasks) => tasks.filter((t) => ['accepted', 'en_route'].includes(t.status)).map((t) => <TaskCard key={t.id} t={t} reload={s.reload} />)}</Async>
      {sampleTasksForStatuses(sampleStatuses, (status) => ['accepted', 'en_route'].includes(status)).map((t) => (
        <TaskCard key={t.id} t={t} demo demoStatus={sampleStatuses[t.id]} onDemoStatus={updateSampleStatus} />
      ))}
      <h3>Completed incidents</h3>
      <Async state={s}>{(tasks) => tasks.filter((t) => t.status === 'completed').map((t) => <TaskCard key={t.id} t={t} reload={s.reload} />)}</Async>
      {sampleTasksForStatuses(sampleStatuses, (status) => status === 'completed').map((t) => (
        <TaskCard key={t.id} t={t} demo demoStatus={sampleStatuses[t.id]} onDemoStatus={updateSampleStatus} />
      ))}
      <SampleDisasterCases statuses={sampleStatuses} onStatusChange={updateSampleStatus} />
    </>
  );
}

export function Inventory() {
  const { toast, user } = useContext(Ctx);
  const s = useLoad(async () => {
    const [resourcesResult, vehiclesResult] = await Promise.allSettled([
      api('/resources'),
      api('/advanced/vehicles'),
    ]);
    return {
      resources: resourcesResult.status === 'fulfilled' && Array.isArray(resourcesResult.value)
        ? resourcesResult.value
        : [],
      vehicles: vehiclesResult.status === 'fulfilled' && Array.isArray(vehiclesResult.value)
        ? vehiclesResult.value
        : [],
      resourcesError: resourcesResult.status === 'rejected'
        ? resourcesResult.reason.message
        : resourcesResult.status === 'fulfilled' && !Array.isArray(resourcesResult.value)
          ? 'Unexpected response from the resource service.'
          : '',
      vehiclesError: vehiclesResult.status === 'rejected'
        ? vehiclesResult.reason.message
        : vehiclesResult.status === 'fulfilled' && !Array.isArray(vehiclesResult.value)
          ? 'Unexpected response from the vehicle service.'
          : '',
    };
  });
  const [name, setName] = useState('medical_kits');
  const [qty, setQty] = useState(10);
  const [vehicle, setVehicle] = useState({
    type: 'ambulance',
    quantity: 1,
    latitude: user?.lat ?? '',
    longitude: user?.lon ?? '',
    service_area: '',
  });
  async function add(e) {
    e.preventDefault();
    try { await api('/resources', 'POST', { name, quantity: Number(qty) }); toast('Stock added'); s.reload(); } catch (err) { toast(err.message); }
  }
  async function addVehicle(e) {
    e.preventDefault();
    if (!hasValidCoordinates(vehicle.latitude, vehicle.longitude)) {
      toast('Search for the vehicle base location before saving.');
      return;
    }
    try {
      await api('/advanced/vehicles', 'POST', {
        ...vehicle,
        quantity: Number(vehicle.quantity),
        latitude: Number(vehicle.latitude),
        longitude: Number(vehicle.longitude),
      });
      toast('Vehicles registered');
      setVehicle((current) => ({ ...current, quantity: 1 }));
      s.reload();
    } catch (err) {
      toast(err.message);
    }
  }
  return (
    <>
      <Async state={s}>
        {(data) => {
          const rs = data.resources;
          const vehicleRows = data.vehicles;
          return (
            <>
            <h3>Resource inventory</h3>
            {data.resourcesError && (
              <div className="alert" role="status">
                Could not load resource inventory: {data.resourcesError}{' '}
                <button className="btn sm gray" onClick={s.reload}>Retry</button>
              </div>
            )}
            <Card>
              <table>
                <tbody>
                  <tr className="mute"><td>Resource</td><td>Available</td><td>Allocated</td></tr>
                  {rs.map((r) => <tr key={r.id}><td>{LBL(r.name)}</td><td>{r.available}</td><td>{r.allocated}</td></tr>)}
                </tbody>
              </table>
            </Card>
            <form className="card" onSubmit={add}>
              <h3>Add stock</h3>
              <label>Resource</label>
              <select value={name} onChange={(e) => setName(e.target.value)}>
                {['medical_kits', 'food_kits', 'clothing_kits', 'ambulances'].map((n) => <option key={n} value={n}>{LBL(n)}</option>)}
              </select>
              <label>Quantity</label><input type="number" min="1" value={qty} onChange={(e) => setQty(e.target.value)} required />
              <button className="btn" style={{ marginTop: 10 }}>+ Add Resource</button>
            </form>

            <h3>Vehicles</h3>
            {data.vehiclesError && (
              <div className="alert" role="status">
                Could not load vehicles: {data.vehiclesError}{' '}
                <button className="btn sm gray" onClick={s.reload}>Retry</button>
              </div>
            )}
            {vehicleRows.map((row) => (
              <Card key={row.id}>
                <div className="row">
                  <b>{LBL(row.data?.type || 'vehicle')} · {row.data?.quantity ?? '—'}</b>
                  <span className="mute">{row.status || 'Status unknown'}</span>
                </div>
                {row.data?.service_area && <p className="mute" style={{ marginTop: 4 }}>Service area: {row.data.service_area}</p>}
                {row.data?.latitude != null && row.data?.longitude != null && (
                  <p className="mute">
                    Base location: <PlaceName
                      latitude={row.data.latitude}
                      longitude={row.data.longitude}
                      locationName={row.location_name || row.data.location_name}
                    />
                  </p>
                )}
              </Card>
            ))}
            {!data.vehiclesError && !vehicleRows.length && <div className="card mute">No registered vehicles.</div>}

            <form className="card" onSubmit={addVehicle}>
              <h3>Register vehicles</h3>
              <label>Type
                <select value={vehicle.type} onChange={(e) => setVehicle({ ...vehicle, type: e.target.value })}>
                  <option value="ambulance">Ambulance</option>
                  <option value="fire_truck">Fire truck</option>
                </select>
              </label>
              <label>Quantity<input type="number" min="1" value={vehicle.quantity} onChange={(e) => setVehicle({ ...vehicle, quantity: e.target.value })} required /></label>
              <LocationField
                label="Vehicle base location"
                latitude={vehicle.latitude}
                longitude={vehicle.longitude}
                required
                onChange={({ latitude, longitude, placeName }) => setVehicle((current) => ({
                  ...current,
                  latitude,
                  longitude,
                  location_name: placeName,
                }))}
              />
              <label>Service area<input value={vehicle.service_area} onChange={(e) => setVehicle({ ...vehicle, service_area: e.target.value })} /></label>
              <button className="btn">Save vehicles</button>
            </form>
            </>
          );
        }}
      </Async>
    </>
  );
}
