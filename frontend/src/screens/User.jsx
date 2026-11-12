import { useContext, useEffect, useRef, useState } from 'react';
import { api, apiMultipart } from '../api';
import { Ctx } from '../ctx';
import { getSavedCurrentLocation } from '../location';
import LocationField, { hasValidCoordinates } from '../LocationName';
import LocationPicker from '../LocationPicker';
import { useLoad } from '../useLoad';
import { Async, Card, Seg, Tag } from '../ui';
import { ago, forecastDayLabel, formatForecastDate, plan } from '../helpers';
import { displayPlaceLabel, isPlaceLabelUsable } from './weatherModel';
import HomeSachetAlerts from './HomeSachetAlerts';

export function WeatherCard({ w }) {
  if (!w || w.available === false) return <Card><h3>Weather</h3><span className="mute">Weather data is unavailable in frontend preview mode.</span></Card>;
  return (
    <Card>
      <div className="row">
        <div>
          <h3>Weather · {displayPlaceLabel(w.city, 'Selected location')}</h3>
          <span className="mute">{w.condition || ''}{w.temp != null ? ` · ${w.temp}°C` : ''} · Flood chance: {w.flood_chance}</span>
        </div>
        <span style={{ fontSize: 32 }}>🌧️</span>
      </div>
      {(w.forecast || []).length > 0 && (
        <div className="weather-card-forecast" style={{ marginTop: 8 }}>
          {w.forecast.slice(0, 4).map((d) => (
            <div key={`${d.date || d.day}`} className="stat" style={{ textAlign: 'center', padding: 6 }}>
              <b style={{ fontSize: 12 }}>{forecastDayLabel(d.date)}</b>
              <span className="mute" style={{ fontSize: 10 }}>{formatForecastDate(d.date)}</span>
              <span className="mute" style={{ fontSize: 10 }}>{d.condition || '—'}</span>
              <b style={{ fontSize: 13 }}>{d.max ?? '–'}°</b>
              <span className="mute">{d.min ?? '–'}°</span>
            </div>
          ))}
        </div>
      )}
      <div className="mute" style={{ marginTop: 6 }}>Source: {w.source || 'not available yet'} · rainfall outlook, not an official warning</div>
    </Card>
  );
}

export function ReqCard({ i }) {
  return (
    <Card>
      <div className="row">
        <div><h3>{i.title}</h3><span className="mute">{i.people_affected} people · {ago(i.created_at)} · #{i.id}</span></div>
        <Tag text={i.severity} />
      </div>
      <div className="mute" style={{ marginTop: 6 }}>
        Status: <b>{i.status.replace('_', ' ')}</b> · AI confidence {Math.round((i.confidence || 0) * 100)}%<br />
        Predicted needs: {plan(i.needs)}
      </div>
    </Card>
  );
}

export function UserHome() {
  const { go, loc } = useContext(Ctx);
  const [reportOpen, setReportOpen] = useState(
    () => sessionStorage.getItem('resq_report_capture_pending') === 'true',
  );
  const incidentsState = useLoad(() => api('/incidents'));
  const weatherState = useLoad(
    () => Number.isFinite(loc.lat) && Number.isFinite(loc.lon)
      ? api(`/weather?city=${encodeURIComponent(loc.city || 'Current location')}&lat=${loc.lat}&lon=${loc.lon}`)
      : Promise.resolve({ available: false, source: 'Set your dashboard location to see local weather.' }),
    [loc.city, loc.lat, loc.lon],
  );

  return (
    <>
          <HomeSachetAlerts />
          <LocationPicker />
          <div className="row">
            <button className="btn red" style={{ flex: 1 }} onClick={() => setReportOpen((open) => !open)}>
              {reportOpen ? 'Close report form' : '📣 Report Emergency'}
            </button>
            <a
              className="btn emergency-call"
              href="tel:112"
              aria-label="Call India's emergency number 112"
              style={{ flex: 1, display: 'block', textAlign: 'center', textDecoration: 'none' }}
            >
              📞 Call India 112
            </a>
          </div>
          {reportOpen && <Report onClose={() => setReportOpen(false)} />}
          <Async state={weatherState}>{(w) => <WeatherCard w={w} />}</Async>
          <button className="btn gray" onClick={() => go('weather')}>🌦️ Open weather &amp; alerts</button>
          <button className="btn gray" onClick={() => go('map')}>🏥 Find a safe area and route</button>
          <h3>My recent requests</h3>
          <Async state={incidentsState}>
            {(inc) => (
              <>
                {inc.slice(0, 3).map((i) => <ReqCard key={i.id} i={i} />)}
                {inc.length === 0 && <div className="card mute">No reports yet.</div>}
              </>
            )}
          </Async>
    </>
  );
}

function initialReportForm() {
  return {
    type: 'flood',
    area: '',
    description: '',
    lat: '22.5726',
    lon: '88.3639',
    people_affected: 25,
    urgency: 'High',
    hazard_intensity: 6,
    road_blocked: false,
  };
}

export function Requests() {
  const s = useLoad(() => api('/incidents'));
  return (
    <>
      <h3>My Requests</h3>
      <Async state={s}>{(inc) => (inc.length ? inc.map((i) => <ReqCard key={i.id} i={i} />) : <div className="card mute">Nothing yet.</div>)}</Async>
    </>
  );
}

export function Report({ onClose }) {
  const { go, toast, setLoc } = useContext(Ctx);
  const [f, setF] = useState(() => {
    const initial = initialReportForm();
    const currentLocation = getSavedCurrentLocation();
    if (currentLocation) {
      initial.lat = currentLocation.lat.toFixed(5);
      initial.lon = currentLocation.lon.toFixed(5);
    }
    const savedDraft = sessionStorage.getItem('resq_report_draft');
    if (!savedDraft) return initial;
    try { return { ...initial, ...JSON.parse(savedDraft) }; }
    catch { return initial; }
  });
  const [busy, setBusy] = useState(false);
  const [media, setMedia] = useState(null);
  const [mediaPreview, setMediaPreview] = useState('');
  const photoCapture = useRef(null);
  const videoCapture = useRef(null);
  const mediaPicker = useRef(null);
  const set = (k, v) => setF((p) => ({ ...p, [k]: v }));
  const text = (k) => (e) => set(k, e.target.value);

  useEffect(() => {
    sessionStorage.removeItem('resq_report_capture_pending');
    const clearCaptureRecovery = () => {
      window.setTimeout(() => sessionStorage.removeItem('resq_report_capture_pending'), 500);
    };
    window.addEventListener('focus', clearCaptureRecovery);
    return () => window.removeEventListener('focus', clearCaptureRecovery);
  }, []);

  useEffect(() => {
    if (!media) {
      setMediaPreview('');
      return undefined;
    }
    const url = URL.createObjectURL(media);
    setMediaPreview(url);
    return () => URL.revokeObjectURL(url);
  }, [media]);

  function selectMedia(event) {
    const file = event.target.files?.[0] || null;
    event.target.value = '';
    sessionStorage.removeItem('resq_report_capture_pending');
    if (!file) return;
    const isImage = file.type.startsWith('image/');
    const isVideo = file.type.startsWith('video/');
    if (!isImage && !isVideo) {
      toast('Choose an image or video file');
      return;
    }
    const supportedTypes = isImage
      ? ['image/jpeg', 'image/png', 'image/webp']
      : ['video/mp4', 'video/webm', 'video/quicktime', 'video/3gpp', 'video/3gpp2'];
    if (!supportedTypes.includes(file.type)) {
      toast(isImage
        ? 'Use a JPEG, PNG, or WebP photo'
        : 'Use an MP4, WebM, MOV, or 3GPP video');
      return;
    }
    const maxBytes = (isImage ? 5 : 25) * 1024 * 1024;
    if (file.size > maxBytes) {
      toast(`${isImage ? 'Photo' : 'Video'} must be under ${isImage ? '5' : '25'} MB`);
      return;
    }
    setMedia(file);
  }

  function openMediaCapture(input) {
    sessionStorage.setItem('resq_report_draft', JSON.stringify(f));
    sessionStorage.setItem('resq_report_capture_pending', 'true');
    input.current?.click();
  }

  async function submit(e) {
    e.preventDefault();
    if (!hasValidCoordinates(f.lat, f.lon)) {
      toast('Search for the incident location before submitting.');
      return;
    }
    setBusy(true);
    try {
      const report = {
        type: f.type, area: f.area, description: f.description, lat: Number(f.lat), lon: Number(f.lon),
        location_name: f.location_name,
        people_affected: Number(f.people_affected), urgency: f.urgency, hazard_intensity: Number(f.hazard_intensity), road_blocked: f.road_blocked };
      let i;
      if (media) {
        const data = new FormData();
        data.append('photo', media);
        data.append('data', JSON.stringify(report));
        i = await apiMultipart('/incidents/with-photo', data);
      } else {
        i = await api('/incidents', 'POST', report);
      }
      sessionStorage.removeItem('resq_report_capture_pending');
      sessionStorage.removeItem('resq_report_draft');
      toast(`Reported. AI severity: ${i.severity} (${Math.round(i.confidence * 100)}% sure)`);
      go('requests');
    } catch (err) { toast(err.message); setBusy(false); }
  }

  return (
    <>
      <button className="btn sm out" style={{ width: 70 }} onClick={() => {
        sessionStorage.removeItem('resq_report_draft');
        sessionStorage.removeItem('resq_report_capture_pending');
        if (onClose) onClose();
        else go('home');
      }}>← Back</button>
      <h3>Report Emergency</h3>
      <form onSubmit={submit}>
        <label>Incident Type</label>
        <select value={f.type} onChange={text('type')}>{['flood', 'cyclone', 'landslide', 'earthquake', 'fire'].map((t) => <option key={t}>{t}</option>)}</select>
        <LocationField
          label="Incident location"
          latitude={f.lat}
          longitude={f.lon}
          required
          onChange={({ latitude, longitude, placeName }) => {
            setF((current) => ({
              ...current,
              lat: latitude,
              lon: longitude,
              location_name: placeName,
              area: isPlaceLabelUsable(current.area) ? current.area : placeName,
            }));
            if (latitude && longitude) {
              setLoc((current) => ({
                ...current,
                lat: Number(latitude),
                lon: Number(longitude),
                city: placeName,
              }));
            }
          }}
        />
        <label>Area / landmark</label><input name="area" value={f.area} onChange={text('area')} required placeholder="e.g. Riverside Area" />
        <label>Description</label><textarea rows="3" value={f.description} onChange={text('description')} placeholder="Water has entered our locality. Need immediate assistance." />
        <label>Evidence photo or video (optional)</label>
        <p className="mute" style={{ margin: '0 0 8px' }}>Take a new photo/video or choose existing media from your phone. Photos up to 5 MB; videos up to 25 MB.</p>
        <div className="row" style={{ flexWrap: 'wrap' }}>
          <button type="button" className="btn sm gray" onClick={() => openMediaCapture(photoCapture)}>📷 Take photo</button>
          <button type="button" className="btn sm gray" onClick={() => openMediaCapture(videoCapture)}>🎥 Record video</button>
          <button type="button" className="btn sm gray" onClick={() => openMediaCapture(mediaPicker)}>Choose from device</button>
        </div>
        <input ref={photoCapture} type="file" accept="image/*" capture="environment" onChange={selectMedia} hidden />
        <input ref={videoCapture} type="file" accept="video/*" capture="environment" onChange={selectMedia} hidden />
        <input ref={mediaPicker} type="file" accept="image/*,video/*" onChange={selectMedia} hidden />
        {media && (
          <div className="card" style={{ marginTop: 8 }}>
            <div className="row">
              <span>{media.name} · {(media.size / (1024 * 1024)).toFixed(1)} MB</span>
              <button type="button" className="btn sm out" onClick={() => setMedia(null)}>Remove</button>
            </div>
            {media.type.startsWith('image/') && mediaPreview && (
              <img src={mediaPreview} alt="Selected incident evidence" style={{ display: 'block', maxWidth: '100%', maxHeight: 220, marginTop: 8, borderRadius: 8 }} />
            )}
            {media.type.startsWith('video/') && (
              <video controls playsInline src={mediaPreview} style={{ display: 'block', width: '100%', maxHeight: 240, marginTop: 8, borderRadius: 8 }}>
                Video preview is not supported by this browser.
              </video>
            )}
          </div>
        )}
        <label>People Affected</label><input name="people_affected" type="number" min="1" max="5000" value={f.people_affected} onChange={text('people_affected')} required />
        <label>Urgency</label><Seg options={['Low', 'Medium', 'High']} value={f.urgency} onChange={(v) => set('urgency', v)} />
        <label>How strong is the hazard? (0 = mild, 10 = extreme)</label>
        <input type="range" min="0" max="10" step="0.5" value={f.hazard_intensity} onChange={text('hazard_intensity')} />
        <label><input type="checkbox" style={{ width: 'auto' }} checked={f.road_blocked} onChange={(e) => set('road_blocked', e.target.checked)} /> Roads are blocked / hard to reach</label>
        <button className="btn" style={{ marginTop: 14 }} disabled={busy}>Submit Report</button>
      </form>
    </>
  );
}
