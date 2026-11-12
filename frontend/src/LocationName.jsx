import { useEffect, useState } from 'react';
import { api } from './api';
import { getCurrentLocation } from './location';
import { hasValidCoordinates, isPlaceLabelUsable, reversePlaceName } from './screens/weatherModel';

export { hasValidCoordinates };

const nameCache = new Map();

function coordinateKey(latitude, longitude) {
  return `${Number(latitude).toFixed(4)},${Number(longitude).toFixed(4)}`;
}

async function resolveLocationName(latitude, longitude) {
  const key = coordinateKey(latitude, longitude);
  if (nameCache.has(key)) return nameCache.get(key);

  const request = api(`/reverse?lat=${encodeURIComponent(latitude)}&lon=${encodeURIComponent(longitude)}`)
    .then((result) => {
      const name = reversePlaceName(result);
      if (!name) throw new Error('No place name was returned.');
      return name;
    })
    .catch((error) => {
      nameCache.delete(key);
      throw error;
    });
  nameCache.set(key, request);
  return request;
}

export function PlaceName({
  latitude,
  longitude,
  locationName = '',
  fallback = 'Location name unavailable',
}) {
  const [name, setName] = useState('');
  const [loading, setLoading] = useState(false);
  const valid = hasValidCoordinates(latitude, longitude);

  useEffect(() => {
    let active = true;
    if (isPlaceLabelUsable(locationName)) {
      setName(locationName.trim());
      setLoading(false);
      return () => { active = false; };
    }
    if (!valid) {
      setName('');
      setLoading(false);
      return () => { active = false; };
    }

    setName('');
    setLoading(true);
    resolveLocationName(latitude, longitude)
      .then((resolved) => {
        if (active) setName(resolved);
      })
      .catch(() => {
        if (active) setName('');
      })
      .finally(() => {
        if (active) setLoading(false);
      });

    return () => { active = false; };
  }, [valid, latitude, longitude, locationName]);

  if (!valid) return fallback;
  return name || (loading ? 'Finding location name…' : fallback);
}

export default function LocationField({
  label = 'Location',
  latitude,
  longitude,
  onChange,
  required = false,
  showCurrentLocation = true,
}) {
  const [query, setQuery] = useState('');
  const [selectedName, setSelectedName] = useState('');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const hasCoordinates = hasValidCoordinates(latitude, longitude);

  useEffect(() => {
    let active = true;
    if (!hasCoordinates) {
      setSelectedName('');
      return () => { active = false; };
    }

    resolveLocationName(latitude, longitude)
      .then((name) => {
        if (active) {
          setSelectedName(name);
          setQuery(name);
          onChange({
            latitude: String(latitude),
            longitude: String(longitude),
            placeName: name,
          });
        }
      })
      .catch(() => {
        if (active) {
          setSelectedName('');
          setQuery('');
          setError('Could not resolve the saved coordinates. Search for a place name to continue.');
        }
      });

    return () => { active = false; };
  }, [hasCoordinates, latitude, longitude]);

  function updateCoordinates(location) {
    onChange({
      latitude: String(location.lat),
      longitude: String(location.lon),
      placeName: location.city || '',
    });
    setSelectedName(location.city || '');
    setQuery(location.city || '');
  }

  async function search(event) {
    event?.preventDefault();
    const term = query.trim();
    if (!term) {
      setError('Enter a city or address to search.');
      return;
    }

    setBusy(true);
    setError('');
    try {
      const result = await api(`/geocode?q=${encodeURIComponent(term)}`);
      const location = {
        lat: Number(result?.lat),
        lon: Number(result?.lon),
      };
      if (!hasValidCoordinates(location.lat, location.lon)) {
        throw new Error('No valid location was returned. Try another place name.');
      }
      const name = reversePlaceName(result) || term;
      nameCache.set(coordinateKey(location.lat, location.lon), Promise.resolve(name));
      updateCoordinates({ ...location, city: name });
    } catch (searchError) {
      setError(searchError.message);
    } finally {
      setBusy(false);
    }
  }

  async function useCurrentLocation() {
    setBusy(true);
    setError('');
    try {
      const location = await getCurrentLocation({ forceCurrent: true });
      const city = await resolveLocationName(location.lat, location.lon);
      updateCoordinates({ ...location, city });
    } catch (locationError) {
      setError(locationError.message || 'Could not find a name for this location.');
    } finally {
      setBusy(false);
    }
  }

  function updateQuery(value) {
    setQuery(value);
    setError('');
    if (hasCoordinates && value !== selectedName) {
      onChange({ latitude: '', longitude: '', placeName: '' });
      setSelectedName('');
    }
  }

  return (
    <div className="location-field">
      <label>{label}</label>
      <div className="weather-search-row">
          <input
            value={query}
            onChange={(event) => updateQuery(event.target.value)}
            onKeyDown={(event) => {
              if (event.key === 'Enter') search(event);
            }}
            placeholder="Search a city, district, or address"
            maxLength={300}
            required={required}
            aria-label={label}
          />
          <button type="button" className="btn sm" onClick={search} disabled={busy}>
            {busy ? 'Searching…' : 'Find'}
          </button>
      </div>
      {showCurrentLocation && (
        <button type="button" className="btn sm gray" onClick={useCurrentLocation} disabled={busy}>
          {busy ? 'Finding…' : '📍 Use current location'}
        </button>
      )}
      {!query && hasCoordinates && (
        <p className="mute" role="status">{selectedName || 'Finding location name…'}</p>
      )}
      {error && <p className="alert" role="status">{error}</p>}
    </div>
  );
}
