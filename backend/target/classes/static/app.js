'use strict';
const $app = document.getElementById('app');
const st = {user: null, token: localStorage.getItem('resq_token'), tab: 'home', sub: null, auth: 'login',
            itab: 'Overview', filter: 'All', plan: null, chk: [0, 0, 0, 0, 0]};
const NAV = {
  user:  [['home','⌂','Home'], ['requests','☰','Requests'], ['insights','✦','Insights'], ['profile','👤','More']],
  ngo:   [['home','⌂','Home'], ['tasks','✔','Tasks'], ['inventory','▣','Inventory'], ['insights','✦','Insights'], ['profile','👤','More']],
  admin: [['home','▦','Dashboard'], ['incidents','⚠','Incidents'], ['alerts','📢','Alerts'], ['insights','✦','Insights'], ['profile','👤','More']]};
const SEVC = {Low: '#17a08c', Medium: '#f5a524', High: '#e5484d', Critical: '#b4232a'};
const TITLE = {user: 'ResQ Network', ngo: 'NGO Relief', admin: 'Admin Portal'};
const LOGO = `<svg width="26" height="26" viewBox="0 0 24 24"><path d="M12 2l8 3v6c0 5-3.5 9-8 11-4.5-2-8-6-8-11V5z" fill="#17a08c"/><path d="M8 12l3 3 5-6" stroke="#fff" stroke-width="2" fill="none"/></svg>`;

// ---------- small helpers ----------
const esc = s => String(s ?? '').replace(/[&<>"]/g, c => ({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;'}[c]));
const LBL = n => n.replace(/_/g, ' ').replace(/\b\w/g, c => c.toUpperCase());
const tag = (t, c) => `<span class="tag" style="background:${c || SEVC[t] || '#8aa0a8'}">${esc(t)}</span>`;
const stat = (l, v) => `<div class="stat"><span class="mute">${l}</span><b>${v}</b></div>`;
const plan = p => Object.entries(p).filter(e => e[1] > 0).map(e => `${LBL(e[0])}: ${e[1]}`).join(' · ') || '—';
function ago(iso) {
  const m = Math.max(0, Math.round((Date.now() - new Date(iso + (iso.endsWith('Z') || iso.includes('+') ? '' : 'Z'))) / 60000));
  return m < 60 ? `${m} min ago` : m < 1440 ? `${Math.round(m / 60)} hr ago` : `${Math.round(m / 1440)} d ago`;
}
function toast(m) {
  const t = document.getElementById('toast'); t.textContent = m; t.className = 'on';
  clearTimeout(toast.t); toast.t = setTimeout(() => t.className = '', 2600);
}
async function api(path, method = 'GET', body) {
  const r = await fetch('/api' + path, {method, body: body ? JSON.stringify(body) : undefined,
    headers: {'Content-Type': 'application/json', ...(st.token ? {Authorization: 'Bearer ' + st.token} : {})}});
  const d = await r.json().catch(() => ({}));
  if (r.status === 401 && st.token) { logout(); throw new Error('Please sign in again'); }
  if (!r.ok) {
    const detail = [d.detail, d.message, d.error].find(value => typeof value === 'string' && value.trim());
    throw new Error(detail || `Request failed (HTTP ${r.status}).`);
  }
  return d;
}
function formData(f) {
  const d = Object.fromEntries(new FormData(f));
  f.querySelectorAll('.seg').forEach(s => d[s.dataset.name] = s.dataset.val);
  f.querySelectorAll('input[type=checkbox]').forEach(c => d[c.name] = c.checked);
  return d;
}
const seg = (name, opts, val) => `<div class="seg" data-name="${name}" data-val="${val}">${opts.map(o =>
  `<button type="button" data-act="seg" data-v="${o}" class="${o === val ? 'on' : ''}">${o}</button>`).join('')}</div>`;
function logout() { localStorage.removeItem('resq_token'); st.token = null; st.user = null; st.tab = 'home'; st.sub = null; render(); }

// ---------- charts ----------
const DCOL = ['#2f80ed', '#f5a524', '#17a08c', '#7bd88f', '#8aa0a8'];
function donut(items) {
  let o = 0;
  return `<svg viewBox="0 0 100 100" width="110">${items.map((d, i) => {
    const l = d.percent * 2.513, s = `<circle cx="50" cy="50" r="38" fill="none" stroke="${DCOL[i % 5]}" stroke-width="18" stroke-dasharray="${l} 251.3" stroke-dashoffset="${-o}" transform="rotate(-90 50 50)"/>`;
    o += l; return s; }).join('')}</svg>`;
}
function bars(rows) {
  const mx = Math.max(...rows.map(r => Math.max(r.deaths, r.injuries)), 1), w = 320 / rows.length;
  return `<svg viewBox="0 0 340 150" width="100%">${rows.map((r, i) => {
    const x = 10 + i * w, a = r.deaths * 100 / mx, b = r.injuries * 100 / mx;
    return `<rect x="${x}" y="${115 - a}" width="${w / 2 - 2}" height="${a}" fill="#e5484d" rx="2"/><rect x="${x + w / 2}" y="${115 - b}" width="${w / 2 - 2}" height="${b}" fill="#f5a524" rx="2"/><text x="${x + w / 2}" y="132" font-size="8" fill="#93b0b8" text-anchor="middle">${r.year}</text>`; }).join('')}</svg>`;
}

// ---------- screens (views) ----------
const V = {};
function authView() {
  const reg = st.auth === 'register';
  return `<main style="justify-content:center"><div class="hero"><h2>${LOGO} ResQ Network</h2>
  <p style="margin-top:14px;font-size:20px;font-weight:700">Together, we respond faster.</p>
  <p style="font-size:12px;opacity:.85;margin-top:6px">Connecting affected communities, relief organizations and emergency coordinators.</p></div>
  <div class="tabs" style="margin:0"><button class="${reg ? '' : 'on'}" data-act="authtab" data-v="login">Sign in</button><button class="${reg ? 'on' : ''}" data-act="authtab" data-v="register">Register</button></div>
  <form data-form="${reg ? 'register' : 'login'}">
   ${reg ? `<label>Full name</label><input name="name" required><label>Account type</label>${seg('role', ['user', 'ngo'], 'user')}<label>Organization (NGOs only)</label><input name="org_name">` : ''}
   <label>Email address</label><input name="email" type="email" required placeholder="Enter your email">
   <label>Password</label><input name="password" type="password" required minlength="6" placeholder="Enter your password">
   <button class="btn" style="margin-top:14px">${reg ? 'Create account' : 'Sign in'}</button></form>
  ${reg ? '' : `<div class="mute" style="text-align:center">Demo: <a href="#" data-act="demo" data-e="user@resq.com" data-p="user123">User</a> ·
   <a href="#" data-act="demo" data-e="ngo@resq.com" data-p="ngo123">NGO</a> · <a href="#" data-act="demo" data-e="admin@resq.com" data-p="admin123">Admin</a></div>`}</main>`;
}
const reqCard = i => `<div class="card"><div class="row"><div><h3>${esc(i.title)}</h3><span class="mute">${i.people_affected} people · ${ago(i.created_at)} · #${i.id}</span></div>${tag(i.severity)}</div>
  <div class="mute" style="margin-top:6px">Status: <b>${LBL(i.status)}</b> · AI confidence ${Math.round((i.confidence || 0) * 100)}%<br>Predicted needs: ${plan(i.needs)}</div></div>`;

V.user_home = async () => {
  const [al, inc, w] = await Promise.all([api('/alerts'), api('/incidents'), api('/weather')]);
  return `${al[0] ? `<div class="alert">⚠ <b>Alert</b> (${esc(al[0].target_area)})<br>${esc(al[0].message)}</div>` : ''}
  <button class="btn red" data-act="sub" data-v="report">📣 Report Emergency</button>
  <div class="card row"><div><h3>Weather Update</h3><span class="mute">${esc(w.city)}<br>${esc(w.condition)}, ${w.temp}°C · Flood chance: ${w.flood_chance}</span></div><span style="font-size:32px">🌧️</span></div>
  <h3>My recent requests</h3>${inc.slice(0, 3).map(reqCard).join('') || '<div class="card mute">No reports yet.</div>'}`;
};
V.report = async () => `<button class="btn sm out" style="width:70px" data-act="sub" data-v="">← Back</button><h3>Report Emergency</h3>
 <form data-form="report"><label>Incident Type</label><select name="type">${['flood','cyclone','landslide','earthquake','fire'].map(t => `<option>${t}</option>`).join('')}</select>
 <label>Area / landmark</label><input name="area" required placeholder="e.g. Riverside Area">
 <label>Description</label><textarea name="description" rows="3" placeholder="Water has entered our locality. Need immediate assistance."></textarea>
 <label>Location (latitude, longitude)</label><div class="grid"><input name="lat" value="22.5726" required><input name="lon" value="88.3639" required></div>
 <button type="button" class="btn sm gray" style="margin-top:6px" data-act="locate">📍 Use my current location</button>
 <label>People Affected</label><input name="people_affected" type="number" min="1" max="5000" value="25" required>
 <label>Urgency</label>${seg('urgency', ['Low', 'Medium', 'High'], 'High')}
 <label>How strong is the hazard? (0 = mild, 10 = extreme)</label><input name="hazard_intensity" type="range" min="0" max="10" step="0.5" value="6">
 <label><input type="checkbox" name="road_blocked" style="width:auto"> Roads are blocked / hard to reach</label>
 <button class="btn" style="margin-top:14px">Submit Report</button></form>`;
V.user_requests = async () => `<h3>My Requests</h3>${(await api('/incidents')).map(reqCard).join('') || '<div class="card mute">Nothing yet.</div>'}`;

const taskCard = t => {
  const next = {assigned: [['accepted', 'Accept'], ['declined', 'Decline']], accepted: [['en_route', 'Start – En route']], en_route: [['completed', 'Mark completed']]}[t.status] || [];
  return `<div class="card"><div class="row"><div><h3>${esc(t.incident.title)}</h3><span class="mute">${t.distance_km} km · ETA ${t.eta_hours} hrs</span></div>${tag(t.incident.severity)}</div>
  <div class="mute" style="margin:6px 0">Bring: ${plan(t.plan)}<br>Status: <b>${LBL(t.status)}</b></div>
  <div class="row" style="justify-content:flex-start">${next.map(n => `<button class="btn sm ${n[0] === 'declined' ? 'out' : ''}" data-act="task" data-id="${t.id}" data-v="${n[0]}">${n[1]}</button>`).join('')}</div></div>`;
};
V.ngo_home = async () => {
  const [s, tasks] = await Promise.all([api('/stats'), api('/tasks')]);
  const pend = tasks.filter(t => t.status === 'assigned');
  return `<div class="card" style="background:var(--n);color:#fff"><div class="row" style="text-align:center"><div><b style="font-size:22px">${s.active_tasks}</b><br>Active Tasks</div><div><b style="font-size:22px">${s.pending}</b><br>Pending</div><div><b style="font-size:22px">${s.capacity}%</b><br>Capacity used</div></div></div>
  <h3>New requests for you</h3>${pend.map(taskCard).join('') || '<div class="card mute">No new requests. 🎉</div>'}`;
};
V.ngo_tasks = async () => `<h3>All Tasks</h3>${(await api('/tasks')).map(taskCard).join('') || '<div class="card mute">No tasks yet.</div>'}`;
V.ngo_inventory = async () => {
  const rs = await api('/resources');
  return `<h3>Resource Inventory</h3><div class="card"><table><tr class="mute"><td>Resource<td>Available<td>Allocated</tr>${rs.map(r => `<tr><td>${LBL(r.name)}<td>${r.available}<td>${r.allocated}</tr>`).join('')}</table></div>
  <form data-form="addres" class="card"><h3>Add stock</h3><label>Resource</label><select name="name">${['medical_kits','food_kits','clothing_kits','ambulances'].map(n => `<option value="${n}">${LBL(n)}</option>`).join('')}</select>
  <label>Quantity</label><input name="quantity" type="number" min="1" value="10" required><button class="btn" style="margin-top:10px">+ Add Resource</button></form>`;
};

const queueCard = i => `<div class="card"><div class="row"><div><h3>${esc(i.title)}</h3><span class="mute">${i.people_affected} people · ${ago(i.created_at)} · score ${i.severity_score}</span></div>${tag(i.severity)}</div>
  <div class="mute" style="margin:6px 0">Needs: ${plan(i.needs)}<br>Status: <b>${LBL(i.status)}</b></div>
  ${i.status === 'open' ? `<button class="btn sm" data-act="allocate" data-id="${i.id}">⚡ AI Allocate</button>` : ''}</div>`;
const planCard = p => !p ? '' : `<div class="ok"><b>AI allocation for ${esc(p.incident.title)}</b><br>${p.tasks.map(t => `✔ ${esc(t.ngo)} (${t.distance_km} km, ETA ${t.eta_hours} h): ${plan(t.plan)}`).join('<br>') || 'No NGO had stock.'}
  ${Object.keys(p.shortfall).length ? `<br>⚠ Still missing: ${plan(p.shortfall)}` : ''}</div>`;
V.admin_home = async () => {
  const [s, inc] = await Promise.all([api('/stats'), api('/incidents?status=open')]);
  return `<div class="grid">${stat('Users', s.users)}${stat('NGOs', s.ngos)}${stat('Active Incidents', s.active_incidents)}${stat('Resources', s.resources)}</div>
  ${planCard(st.plan)}<h3>Priority Request Queue</h3>${inc.slice(0, 5).map(queueCard).join('') || '<div class="card mute">No open incidents.</div>'}`;
};
V.admin_incidents = async () => {
  let inc = await api('/incidents');
  const f = st.filter;
  if (f === 'Open') inc = inc.filter(i => i.status === 'open'); else if (f === 'Critical') inc = inc.filter(i => i.severity === 'Critical');
  return `<div class="tabs" style="margin-top:-4px">${['All', 'Open', 'Critical'].map(x => `<button class="${f === x ? 'on' : ''}" data-act="filter" data-v="${x}">${x}</button>`).join('')}</div>
  ${planCard(st.plan)}${inc.map(queueCard).join('') || '<div class="card mute">Nothing here.</div>'}`;
};
V.admin_alerts = async () => `<h3>Send Emergency Alert</h3><form data-form="alert"><label>Message</label><textarea name="message" rows="3" required>Heavy rainfall is expected in your area. Avoid unnecessary travel and move to safe locations.</textarea>
  <label>Target Area</label><select name="target_area"><option>All Affected Areas</option><option>Riverside Area</option><option>Coastal Region</option></select><button class="btn" style="margin-top:12px">Send Alert</button></form>
  <h3>Sent alerts</h3>${(await api('/alerts')).map(a => `<div class="card"><b>${esc(a.target_area)}</b> <span class="mute">${ago(a.created_at)}</span><br>${esc(a.message)}</div>`).join('')}`;

V.insights = async () => {
  const d = await api('/insights'), T = ['Overview', 'Historical', 'Forecast', 'Preparedness'];
  let b = '';
  if (st.itab === 'Overview') b = `<div class="grid">${stat('Total Deaths', d.totals.deaths.toLocaleString())}${stat('Total Injured', d.totals.injured.toLocaleString())}${stat('Economic Loss', '$' + d.totals.loss_billion + 'B')}${stat('Area Affected', d.totals.area_km2.toLocaleString() + ' km²')}</div>
   <div class="card"><h3>Disaster Types</h3><div class="row">${donut(d.by_type)}<div style="flex:1">${d.by_type.map((x, i) => `<div class="row" style="font-size:12px"><span><i class="dot" style="background:${DCOL[i % 5]}"></i>${x.type}</span><b>${x.percent}%</b></div>`).join('')}</div></div></div>
   <h3>Recent Events</h3>${d.recent.map(e => `<div class="card"><h3>${esc(e.title)}</h3><span class="mute">${e.year} · ${e.deaths} deaths</span></div>`).join('')}`;
  if (st.itab === 'Historical') b = `<div class="card"><h3>Deaths &amp; Injuries by year</h3>${bars(d.by_year)}<div class="mute"><i class="dot" style="background:#e5484d"></i>Deaths <i class="dot" style="background:#f5a524"></i>Injuries</div></div>
   <div class="grid">${stat('Live open incidents', d.live.open)}${stat('Live critical', d.live.critical)}</div>`;
  if (st.itab === 'Forecast') b = `<div class="card"><h3>Risk Indicators</h3>${d.forecast.map(x => `<div class="row" style="padding:8px 0;border-top:1px solid var(--line)"><span>${x.type} risk</span>${tag(x.risk, {High: '#e5484d', Medium: '#f5a524', Low: '#17a08c'}[x.risk])}</div>`).join('')}</div>
   <div class="card mute">Simple estimate: disaster types that caused the most deaths in the last 3 years rank highest. Not a guarantee of future outcomes.</div>`;
  if (st.itab === 'Preparedness') { const L = ['Pre-position medical kits', 'Strengthen early warning systems', 'Update evacuation plans', 'Train volunteer response teams', 'Map and stock safe shelters'];
   b = `<div class="card"><h3>Recommended Actions</h3>${L.map((x, i) => `<div class="chk" data-act="chk" data-i="${i}"><span class="box ${st.chk[i] ? 'on' : ''}">${st.chk[i] ? '✓' : ''}</span>${x}</div>`).join('')}</div>`; }
  return `<div class="tabs">${T.map(t => `<button class="${st.itab === t ? 'on' : ''}" data-act="itab" data-v="${t}">${t}</button>`).join('')}</div>${b}`;
};
V.profile = async () => `<div class="card"><h3>${esc(st.user.name)}</h3><span class="mute">${esc(st.user.email)} · ${st.user.role.toUpperCase()}${st.user.org_name ? ' · ' + esc(st.user.org_name) : ''}</span></div>
  ${st.user.role === 'admin' ? '<button class="btn gray" data-act="retrain">🔁 Retrain AI models</button>' : ''}<button class="btn out" data-act="logout">Log Out</button>`;

// ---------- drawing the page ----------
async function render() {
  if (!st.user) { $app.innerHTML = authView(); return; }
  const role = st.user.role, t = st.tab;
  const key = st.sub || (t === 'insights' || t === 'profile' || t === 'map' ? t : role + '_' + t);
  let body;
  try { body = await V[key](); } catch (e) { body = `<div class="alert">⚠ ${esc(e.message)}</div>`; }
  const title = t === 'insights' ? 'Risk &amp; Disaster Insights' : TITLE[role];
  $app.innerHTML = `<div class="hd">${LOGO}<b>${title}</b></div><main class="${t === 'insights' && !st.sub ? 'dk' : ''}">${body}</main>
  <nav>${NAV[role].map(n => `<button class="${t === n[0] && !st.sub ? 'on' : ''}" data-act="nav" data-v="${n[0]}"><span>${n[1]}</span>${n[2]}</button>`).join('')}</nav>`;
  if (t === 'map' && !st.sub && window.initMap) window.initMap();
}

// ---------- what happens when you click ----------
const ACT = {
  seg: el => { el.parentElement.dataset.val = el.dataset.v; el.parentElement.querySelectorAll('button').forEach(b => b.classList.toggle('on', b === el)); },
  authtab: el => { st.auth = el.dataset.v; render(); },
  demo: el => { document.querySelector('[name=email]').value = el.dataset.e; document.querySelector('[name=password]').value = el.dataset.p; },
  nav: el => { st.tab = el.dataset.v; st.sub = null; render(); },
  sub: el => { st.sub = el.dataset.v || null; render(); },
  itab: el => { st.itab = el.dataset.v; render(); },
  filter: el => { st.filter = el.dataset.v; render(); },
  chk: el => { st.chk[+el.dataset.i] ^= 1; render(); },
  logout: () => logout(),
  locate: el => navigator.geolocation.getCurrentPosition(p => {
    const f = el.closest('form'); f.lat.value = p.coords.latitude.toFixed(5); f.lon.value = p.coords.longitude.toFixed(5); toast('Location filled in'); },
    () => toast('Could not get your location')),
  allocate: async el => { st.plan = await api(`/incidents/${el.dataset.id}/allocate`, 'POST'); toast('AI allocation done'); render(); },
  task: async el => { await api(`/tasks/${el.dataset.id}/status`, 'POST', {status: el.dataset.v}); toast('Task updated'); render(); },
  retrain: async () => { toast('Training… please wait'); await api('/admin/retrain', 'POST'); toast('Models retrained'); },
  // forms
  login: async f => { const r = await api('/auth/login', 'POST', formData(f)); startSession(r); },
  register: async f => { const r = await api('/auth/register', 'POST', formData(f)); startSession(r); },
  report: async f => {
    const d = formData(f);
    ['lat', 'lon', 'people_affected', 'hazard_intensity'].forEach(k => d[k] = Number(d[k]));
    const i = await api('/incidents', 'POST', d);
    toast(`Reported. AI severity: ${i.severity} (${Math.round(i.confidence * 100)}% sure)`);
    st.sub = null; st.tab = 'requests'; render();
  },
  addres: async f => { const d = formData(f); await api('/resources', 'POST', {name: d.name, quantity: Number(d.quantity)}); toast('Stock added'); render(); },
  alert: async f => { await api('/alerts', 'POST', formData(f)); toast('Alert sent'); render(); },
};
function startSession(r) { st.token = r.token; localStorage.setItem('resq_token', r.token); st.user = r.user; st.tab = 'home'; st.sub = null; render(); }
for (const k in ACT) { const fn = ACT[k]; ACT[k] = async (...a) => { try { await fn(...a); } catch (e) { toast(e.message); } }; }
document.addEventListener('click', e => { const el = e.target.closest('[data-act]'); if (el) { e.preventDefault(); ACT[el.dataset.act](el); } });
document.addEventListener('submit', e => { const f = e.target.closest('form[data-form]'); if (f) { e.preventDefault(); ACT[f.dataset.form](f); } });

(async () => { if (st.token) { try { st.user = await api('/me'); } catch (e) { st.token = null; } } render(); })();


