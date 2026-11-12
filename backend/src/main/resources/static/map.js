'use strict';
// Loaded AFTER app.js. Adds route choices and safe-area routing to the legacy map.

// 1) a Map tab in every bottom menu (placed just before the last item "More")
for (const r in NAV) NAV[r].splice(NAV[r].length - 1, 0, ['map', '🗺', 'Map']);

V.map = async () => `<h3>Live Map</h3>
  ${st.user.role === 'user' ? '<div class="alert">Shelter entries may be demo placeholders. Confirm the location is open and safe before travelling.</div><button class="btn sm gray" data-act="maplocate">📍 Use my current location</button>' : ''}
  <div id="map"></div><div class="mute" id="mapnote">Loading data…</div><div id="maproutepanel"></div>`;

let leafMap = null;
const EVC = {EONET: '#f5a524', FIRMS: '#e5484d'};
let mapLocation = {lat: 22.5726, lon: 88.3639};
let routeLine = null;
let activeRouteOptions = null;

async function initMap() {
  const el = document.getElementById('map');
  if (!el) return;
  if (!window.L) { toast('Map library did not load (internet needed)'); return; }
  if (leafMap) { leafMap.remove(); leafMap = null; }
  leafMap = L.map(el, {preferCanvas: true}).setView(
    st.user.role === 'user' ? [mapLocation.lat, mapLocation.lon] : [22.5, 82],
    st.user.role === 'user' ? 12 : 5,
  );
  L.tileLayer('https://tile.openstreetmap.org/{z}/{x}/{y}.png',
    {maxZoom: 18, attribution: '© OpenStreetMap contributors'}).addTo(leafMap);

  const [ev, ngos, inc, shelters] = await Promise.all([
    api('/events?days=30'), api('/ngos'), api('/incidents'),
    st.user.role === 'user'
      ? api(`/shelters?lat=${mapLocation.lat}&lon=${mapLocation.lon}&km=50`)
      : Promise.resolve([]),
  ]);
  const gNasa = L.layerGroup().addTo(leafMap), gFire = L.layerGroup().addTo(leafMap),
        gInc = L.layerGroup().addTo(leafMap), gNgo = L.layerGroup().addTo(leafMap),
        gShelters = L.layerGroup().addTo(leafMap);

  ev.forEach(e => {
    const fire = e.source === 'FIRMS';
    L.circleMarker([e.lat, e.lon], {radius: fire ? 3 : 7, color: EVC[e.source], fillOpacity: .7, weight: 1})
      .bindPopup(`<b>${esc(e.title)}</b><br>${esc(LBL(e.category))} · ${esc(e.source)}<br>${esc(e.event_time.slice(0, 16).replace('T', ' '))} UTC${e.url ? `<br><a href="${esc(e.url)}" target="_blank" rel="noopener">details</a>` : ''}`)
      .addTo(fire ? gFire : gNasa);
  });
  inc.filter(i => i.lat != null).forEach(i => {
    const isAdmin = st.user.role !== 'user';
    L.circleMarker([i.lat, i.lon], {radius: 10, color: '#10303a', weight: 2, fillColor: SEVC[i.severity] || '#8aa0a8', fillOpacity: .9})
      .bindPopup(`<b>${esc(i.title)}</b><br>${esc(i.severity)} · ${i.people_affected} people · ${esc(LBL(i.status))}${isAdmin ? `<br><a href="#" data-act="maproute" data-id="${i.id}">🚑 Route from ${st.user.role === 'ngo' ? 'my NGO' : 'nearest NGO'}</a>` : ''}`)
      .addTo(gInc);
  });
  ngos.forEach(n => L.circleMarker([n.lat, n.lon], {radius: 6, color: '#1b6ef3', fillColor: '#1b6ef3', fillOpacity: .9})
      .bindPopup(`<b>${esc(n.name)}</b><br>NGO base`).addTo(gNgo));
  shelters.forEach(s => L.circleMarker([s.lat, s.lon], {radius: 9, color: '#fff', weight: 2, fillColor: '#7b61a8', fillOpacity: 1})
    .bindPopup(`<b>${esc(s.name)}</b><br>${s.available_capacity} places available<br>${esc(s.source)}<br><a href="#" data-act="shelterroute" data-lat="${s.lat}" data-lon="${s.lon}" data-name="${esc(s.name)}">🚶 Walking routes to this safe area</a>`)
    .addTo(gShelters));

  L.control.layers(null, {'NASA EONET events': gNasa, 'NASA FIRMS fires': gFire, 'Incidents': gInc, 'NGOs': gNgo, 'Open safe areas': gShelters}, {collapsed: true}).addTo(leafMap);
  document.getElementById('mapnote').innerHTML =
    `${ev.filter(e => e.source === 'EONET').length} NASA events · ${ev.filter(e => e.source === 'FIRMS').length} fire hotspots (last 30 days) · ${inc.length} incidents · ${ngos.length} NGOs · ${shelters.length} open safe areas`;
}

function renderRouteOptions(options, label) {
  activeRouteOptions = options;
  const panel = document.getElementById('maproutepanel');
  if (panel) panel.innerHTML = `<div class="card"><b>${esc(label)}</b>
    <div class="row" style="margin-top:8px">
      <button class="btn sm" data-act="selectroute" data-mode="fastest">Fastest · ${options.fastest.distance_km} km · ${Math.round(options.fastest.duration_min)} min</button>
      <button class="btn sm gray" data-act="selectroute" data-mode="safer">Safer · ${options.safer.distance_km} km · ${Math.round(options.safer.duration_min)} min</button>
    </div><p class="mute" style="margin-top:8px">Dijkstra selects a hazard-avoiding path from available OpenStreetMap route alternatives. Reported hazards are incomplete; verify locally.</p></div>`;
  showRouteOption('fastest');
}

function showRouteOption(mode) {
  if (!activeRouteOptions || !activeRouteOptions[mode]) return;
  const route = activeRouteOptions[mode];
  if (routeLine) routeLine.remove();
  routeLine = L.geoJSON(route.geometry, {style: {color: mode === 'safer' ? '#17a08c' : '#1b6ef3', weight: 5}}).addTo(leafMap);
  leafMap.fitBounds(routeLine.getBounds(), {padding: [30, 30]});
  const panel = document.getElementById('maproutepanel');
  const oldNote = panel && panel.querySelector('.route-note');
  if (oldNote) oldNote.remove();
  const note = document.createElement('p');
  note.className = `route-note ${route.route_verified ? 'ok' : 'alert'}`;
  note.style.marginTop = '8px';
  note.textContent = `${route.routing_algorithm}. ${route.safety_note}`;
  if (panel) panel.querySelector('.card').appendChild(note);
  toast(`${route.distance_km} km by ${route.routing_profile}, about ${Math.round(route.duration_min)} min`);
}

// Route to an incident from the closest NGO (vehicle routing).
ACT.maproute = async el => {
  try {
    const r = await api('/geo/route-nearest?incident_id=' + el.dataset.id);
    renderRouteOptions(r, `${r.ngo} → reported incident`);
  } catch (e) { toast(e.message); }
};

ACT.selectroute = el => showRouteOption(el.dataset.mode);

ACT.shelterroute = async el => {
  try {
    const r = await api(`/route?from_lat=${mapLocation.lat}&from_lon=${mapLocation.lon}&to_lat=${el.dataset.lat}&to_lon=${el.dataset.lon}&profile=walking`);
    renderRouteOptions(r, `${mapLocation.lat.toFixed(3)}, ${mapLocation.lon.toFixed(3)} → ${el.dataset.name}`);
  } catch (e) { toast(e.message); }
};

ACT.maplocate = el => navigator.geolocation.getCurrentPosition(p => {
  mapLocation = {lat: p.coords.latitude, lon: p.coords.longitude};
  initMap().catch(e => toast(e.message));
}, () => toast('Could not get your current location'), {enableHighAccuracy: true, timeout: 10000});

// 3) report form: "Find coordinates from this address" (Nominatim)
const _report = V.report;
V.report = async () => (await _report()).replace('<label>Description</label>',
  '<button type="button" class="btn sm gray" style="margin-top:6px" data-act="geocode">🔎 Find coordinates from this address</button><label>Description</label>');
ACT.geocode = async el => {
  try {
    const f = el.closest('form');
    const g = await api('/geo/geocode?q=' + encodeURIComponent(f.area.value));
    f.lat.value = g.lat.toFixed(5); f.lon.value = g.lon.toFixed(5);
    toast('Found: ' + g.display_name.slice(0, 60));
  } catch (e) { toast(e.message); }
};