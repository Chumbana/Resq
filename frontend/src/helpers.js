export const SEVC = { Low: '#17a08c', Medium: '#f5a524', High: '#e5484d', Critical: '#b4232a' };
export const LEVC = { 1: '#3bb273', 2: '#d9b800', 3: '#f5a524', 4: '#e5484d' };
export const DCOL = ['#2f80ed', '#f5a524', '#17a08c', '#7bd88f', '#8aa0a8'];
export const CITIES = { Kolkata: [22.57, 88.36], Mumbai: [19.08, 72.88], Chennai: [13.08, 80.27], Delhi: [28.61, 77.21], Bhubaneswar: [20.30, 85.82], Guwahati: [26.14, 91.74] };
export const TITLE = { user: 'ResQ Network', ngo: 'NGO Relief', admin: 'Admin Portal' };

// Bottom navigation for each role: [tab id, icon, label]
export const NAV = {
  user: [['home', '⌂', 'Home'], ['weather', '☁', 'Weather'], ['map', '⌖', 'Map']],
  ngo: [['home', '⌂', 'Home'], ['tasks', '✔', 'Tasks'], ['inventory', '▣', 'Inventory'], ['map', '⌖', 'Map']],
  admin: [['home', '▦', 'Dashboard'], ['incidents', '⚠', 'Incidents'], ['alerts', '📢', 'Alerts'], ['resources', '▤', 'Resources']],
};

export const MORE_NAV = {
  user: [['alerts', '!', 'Official Alerts'], ['requests', '☰', 'My Reports'], ['resources', '▤', 'Resources'], ['donations', '♡', 'Donations'], ['insights', '✦', 'Disaster News'], ['profile', '👤', 'Profile']],
  ngo: [['donations', '♡', 'Donations'], ['alerts', '!', 'Alerts'], ['weather', '☁', 'Weather'], ['insights', '✦', 'Disaster News'], ['profile', '👤', 'Profile']],
  admin: [['map', '⌖', 'Map & Hospitals'], ['insights', '✦', 'Disaster News'], ['donations', '♡', 'Donations'], ['profile', '👤', 'Profile']],
};

export const LBL = (n) => n.replace(/_/g, ' ').replace(/\b\w/g, (c) => c.toUpperCase());
export const plan = (p) => Object.entries(p || {}).filter((e) => e[1] > 0).map((e) => `${LBL(e[0])}: ${e[1]}`).join(' · ') || '—';

export function ago(iso) {
  const t = new Date(iso + (iso.endsWith('Z') || iso.includes('+') ? '' : 'Z'));
  const m = Math.max(0, Math.round((Date.now() - t) / 60000));
  return m < 60 ? `${m} min ago` : m < 1440 ? `${Math.round(m / 60)} hr ago` : `${Math.round(m / 1440)} d ago`;
}

export function forecastDayLabel(date) {
  if (!date || !/^\d{4}-\d{2}-\d{2}$/.test(date)) return 'Forecast';
  const [year, month, day] = date.split('-').map(Number);
  const forecastDate = new Date(year, month - 1, day);
  const today = new Date();
  const forecastDay = Date.UTC(year, month - 1, day);
  const todayDay = Date.UTC(today.getFullYear(), today.getMonth(), today.getDate());
  const offset = Math.round((forecastDay - todayDay) / 86400000);
  if (offset === -1) return 'Yesterday';
  if (offset === 0) return 'Today';
  if (offset === 1) return 'Tomorrow';
  return new Intl.DateTimeFormat(undefined, { weekday: 'short' }).format(forecastDate);
}

export function formatForecastDate(date) {
  if (!date || !/^\d{4}-\d{2}-\d{2}$/.test(date)) return '';
  const [year, month, day] = date.split('-').map(Number);
  return new Intl.DateTimeFormat(undefined, { month: 'short', day: 'numeric' })
    .format(new Date(year, month - 1, day));
}

/** Distance in km between two GPS points. */
export function hav(a, b, c, d) {
  const r = Math.PI / 180;
  const x = Math.sin(((c - a) * r) / 2) ** 2 + Math.cos(a * r) * Math.cos(c * r) * Math.sin(((d - b) * r) / 2) ** 2;
  return 12742 * Math.asin(Math.sqrt(x));
}
