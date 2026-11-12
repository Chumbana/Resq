// The ONLY place that talks to Java. VITE_DEMO_MODE lets the UI run without a backend.
const KEY = 'resq_token';
const USER_KEY = 'resq_preview_user';
export const DEMO_MODE = import.meta.env.VITE_DEMO_MODE === 'true';
const API_BASE = (() => {
  const configured = import.meta.env.VITE_API_BASE?.trim();
  if (configured) return configured.replace(/\/$/, '');
  if (typeof window !== 'undefined' && window.Capacitor) return 'http://10.0.2.2:8081';
  return '';
})();
let onUnauthorized = () => {};

export const apiUrl = (path) => `${API_BASE || ''}${path.startsWith('/') ? path : `/${path}`}`;

export const getToken = () => localStorage.getItem(KEY);
export const setToken = (t) => (t ? localStorage.setItem(KEY, t) : localStorage.removeItem(KEY));
export const setUnauthorizedHandler = (fn) => { onUnauthorized = fn; };

function unavailable() {
  throw new Error('Preview mode: this action was not sent to the backend.');
}

function preview(path, method, body) {
  if (method !== 'GET') {
    if (path === '/auth/register') {
      const user = { id: 0, name: body.name, email: body.email, role: body.role, org_name: body.orgName || '' };
      localStorage.setItem(USER_KEY, JSON.stringify(user));
      return { token: 'local-preview-session', user };
    }
    if (path === '/auth/login') {
      const email = (body?.email || '').toLowerCase();
      const role = email.includes('admin') ? 'admin' : email.includes('ngo') ? 'ngo' : 'user';
      const user = { id: 0, name: email.split('@')[0] || 'Preview user', email, role };
      localStorage.setItem(USER_KEY, JSON.stringify(user));
      return { token: 'local-preview-session', user };
    }
    if (path === '/me/profile') {
      const user = { ...JSON.parse(localStorage.getItem(USER_KEY) || '{}'), ...body };
      localStorage.setItem(USER_KEY, JSON.stringify(user));
      return user;
    }
    return unavailable();
  }

  if (path === '/me') return JSON.parse(localStorage.getItem(USER_KEY) || 'null') || { id: 0, name: 'Preview user', email: '', role: 'user' };
  if (path === '/stats') return {};
  if (path === '/map') return { incidents: [], ngos: [], events: [], fires: [] };
  if (path.startsWith('/weather')) return { available: false, source: 'Preview only' };
  if (path.startsWith('/climate')) return { available: false, monthly: [], days: 0 };
  if (path === '/insights') return null;
  if (path.startsWith('/geocode') || path.startsWith('/reverse') || path.startsWith('/route')) {
    throw new Error('This feature needs the backend and is unavailable in preview mode.');
  }
  if (path === '/incidents' || path.startsWith('/incidents?') || path === '/tasks' || path === '/resources' || path === '/alerts' || path.startsWith('/weather/outlook') || path === '/admin/sync-log') return [];
  return null;
}

export async function api(path, method = 'GET', body) {
  if (DEMO_MODE) return preview(path, method, body);
  const token = getToken();
  const r = await fetch(apiUrl('/api' + path), {
    method,
    body: body ? JSON.stringify(body) : undefined,
    headers: { 'Content-Type': 'application/json', ...(token ? { Authorization: 'Bearer ' + token } : {}) },
  });
  const d = await r.json().catch(() => ({}));
  if (r.status === 401 && token) { onUnauthorized(); throw new Error('Please sign in again'); }
  if (!r.ok) throw new Error(typeof d.detail === 'string' ? d.detail : typeof d.message === 'string' ? d.message : typeof d.error === 'string' ? d.error : 'Please check the form fields');
  return d;
}

export async function apiMultipart(path, formData) {
  if (DEMO_MODE) throw new Error('Photo upload needs the backend (not available in preview mode).');
  const token = getToken();
  const r = await fetch(apiUrl('/api' + path), {
    method: 'POST',
    body: formData,
    headers: token ? { Authorization: 'Bearer ' + token } : {},
  });
  const d = await r.json().catch(() => ({}));
  if (r.status === 401 && token) { onUnauthorized(); throw new Error('Please sign in again'); }
  if (!r.ok) throw new Error(d.detail || d.message || d.error || 'Upload failed');
  return d;
}
