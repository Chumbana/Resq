export function getForecastDays(weather) {
  return Array.isArray(weather?.forecast) ? weather.forecast : [];
}

export function getHourlyForecast(weather) {
  return Array.isArray(weather?.hourly_forecast) ? weather.hourly_forecast : [];
}

export function getMatchingAlerts(payload) {
  return Array.isArray(payload?.matching_alerts) ? payload.matching_alerts : [];
}

const GENERIC_PLACE_LABELS = new Set([
  'my location',
  'current location',
  'selected location',
  'saved location',
  'location',
  'location not set',
  'unknown location',
  'my current area',
  'place name unavailable',
  'location name unavailable',
  'your location',
]);

export function isPlaceLabelUsable(label) {
  if (typeof label !== 'string' || !label.trim()) return false;
  const value = label.trim();
  if (GENERIC_PLACE_LABELS.has(value.toLowerCase())) return false;
  return !/^[\s(]*[+-]?\d{1,3}(?:\.\d+)?\s*°?\s*[NS]?\s*(?:[,;/]|\s+)\s*[+-]?\d{1,3}(?:\.\d+)?\s*°?\s*[EW]?[\s)]*$/i.test(value);
}

export function displayPlaceLabel(label, fallback = 'Saved location') {
  return isPlaceLabelUsable(label) ? label.trim() : fallback;
}

export function hasValidCoordinates(latitude, longitude) {
  if (latitude == null || longitude == null || latitude === '' || longitude === '') return false;
  const lat = Number(latitude);
  const lon = Number(longitude);
  return Number.isFinite(lat) && lat >= -90 && lat <= 90
    && Number.isFinite(lon) && lon >= -180 && lon <= 180;
}

export function reversePlaceName(result) {
  const address = result?.address || {};
  const names = [
    address.city,
    address.town,
    address.village,
    address.state,
    result?.city,
    result?.town,
    result?.village,
    result?.state,
    result?.display_name,
  ];
  return names.find(isPlaceLabelUsable)?.trim() || '';
}

export function rainfallCategory({ precipitation_probability, precipitation_mm } = {}) {
  const probabilityValue = Number(precipitation_probability);
  const amountValue = Number(precipitation_mm);
  const probability = precipitation_probability != null
    && precipitation_probability !== ''
    && Number.isFinite(probabilityValue)
    && probabilityValue >= 0
    && probabilityValue <= 100
    ? probabilityValue
    : null;
  const amount = precipitation_mm != null
    && precipitation_mm !== ''
    && Number.isFinite(amountValue)
    && amountValue >= 0
    ? amountValue
    : null;

  if (probability === null && amount === null) return null;
  if (probability >= 70 || amount >= 10) return 'High rain likelihood';
  if (probability >= 30 || amount >= 2) return 'Moderate rain likelihood';
  if ((probability === null || probability <= 10) && (amount === null || amount === 0)) {
    return 'No rain indicated';
  }
  return 'Low rain likelihood';
}

export function alertStatus(alert, now = Date.now()) {
  if (typeof alert?.active === 'boolean') return alert.active ? 'Active' : 'Inactive';
  if (typeof alert?.active === 'string') {
    if (/^(true|yes|active)$/i.test(alert.active)) return 'Active';
    if (/^(false|no|inactive)$/i.test(alert.active)) return 'Inactive';
  }
  if (/^(cancel|cancelled|canceled)$/i.test(alert?.message_type || alert?.messageType || '')) return 'Cancelled';
  if (!alert?.expires_at) return 'Status unavailable';
  const expiry = new Date(alert.expires_at).getTime();
  if (!Number.isFinite(expiry)) return 'Status unavailable';
  return expiry > now ? 'Active' : 'Expired';
}

export function safeSourceUrl(value, fallback) {
  try {
    const url = new URL(value || fallback);
    if (url.protocol === 'https:' || url.protocol === 'http:') return url.href;
  } catch {
    // Use the known provider URL when the backend does not return a valid web URL.
  }
  return fallback;
}
