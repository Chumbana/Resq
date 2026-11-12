const LOCATION_KEY = 'resq_current_location';

export function getSavedCurrentLocation() {
  const stored = localStorage.getItem(LOCATION_KEY);
  if (!stored) return null;

  try {
    const location = JSON.parse(stored);
    const lat = Number(location?.lat);
    const lon = Number(location?.lon);
    if (Number.isFinite(lat) && lat >= -90 && lat <= 90
      && Number.isFinite(lon) && lon >= -180 && lon <= 180) {
      return { lat, lon, ...(typeof location.city === 'string' ? { city: location.city } : {}) };
    }
  } catch {
    localStorage.removeItem(LOCATION_KEY);
    return null;
  }

  localStorage.removeItem(LOCATION_KEY);
  return null;
}

export function setSavedCurrentLocation(location) {
  const lat = Number(location?.lat);
  const lon = Number(location?.lon);
  if (!Number.isFinite(lat) || lat < -90 || lat > 90
    || !Number.isFinite(lon) || lon < -180 || lon > 180) {
    throw new Error('Choose a valid location before saving.');
  }
  localStorage.setItem(LOCATION_KEY, JSON.stringify({
    lat,
    lon,
    ...(typeof location.city === 'string' ? { city: location.city } : {}),
  }));
}

export function getCurrentLocation({ forceCurrent = false } = {}) {
  const saved = forceCurrent ? null : getSavedCurrentLocation();
  if (saved) return Promise.resolve(saved);
  if (!navigator.geolocation) {
    return Promise.reject(new Error('Location is not available in this browser.'));
  }

  return new Promise((resolve, reject) => {
    navigator.geolocation.getCurrentPosition(
      ({ coords }) => {
        const location = { lat: coords.latitude, lon: coords.longitude };
        setSavedCurrentLocation(location);
        resolve(location);
      },
      () => reject(new Error('Could not get your location. Allow location access and try again.')),
      { enableHighAccuracy: true, timeout: 10000 },
    );
  });
}
