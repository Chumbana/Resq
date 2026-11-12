import { useContext, useEffect, useState } from 'react';
import { api } from './api';
import { Ctx } from './ctx';
import { getCurrentLocation, setSavedCurrentLocation } from './location';
import { isPlaceLabelUsable, reversePlaceName } from './screens/weatherModel';
import { Card } from './ui';

async function describeLocation(location) {
  const response = await api(`/reverse?lat=${location.lat}&lon=${location.lon}`);
  return reversePlaceName(response);
}

export default function LocationPicker() {
  const { loc, setLoc } = useContext(Ctx);
  const [editing, setEditing] = useState(false);
  const [query, setQuery] = useState('');
  const [busy, setBusy] = useState(false);
  const [resolvingName, setResolvingName] = useState(false);
  const [error, setError] = useState('');

  useEffect(() => {
    let active = true;
    async function initializeLocation() {
      if (Number.isFinite(loc.lat) && Number.isFinite(loc.lon)) {
        if (isPlaceLabelUsable(loc.city)) return;
        setResolvingName(true);
        setError('');
        try {
          const city = await describeLocation(loc);
          if (!city) throw new Error('No place name was returned.');
          if (active) {
            const next = { ...loc, city };
            setSavedCurrentLocation(next);
            setLoc(next);
          }
        } catch {
          if (active) setError('Could not find a place name. Check your connection and try again.');
        } finally {
          if (active) setResolvingName(false);
        }
        return;
      }

      setBusy(true);
      setError('');
      try {
        const location = await getCurrentLocation({ forceCurrent: true });
        if (active) {
          const next = { ...location, city: 'My location' };
          setSavedCurrentLocation(next);
          setLoc(next);
        }
      } catch (locationError) {
        if (active) setError(locationError.message);
      } finally {
        if (active) setBusy(false);
      }
    }

    initializeLocation();
    return () => { active = false; };
  }, [loc.lat, loc.lon, loc.city, setLoc]);

  async function useDeviceLocation() {
    setBusy(true);
    setError('');
    try {
      const location = await getCurrentLocation({ forceCurrent: true });
      const next = { ...location, city: 'My location' };
      setSavedCurrentLocation(next);
      setLoc(next);
      setEditing(false);
    } catch (locationError) {
      setError(locationError.message);
    } finally {
      setBusy(false);
    }
  }

  async function searchLocation(event) {
    event.preventDefault();
    const address = query.trim();
    if (!address) {
      setError('Enter a city or address.');
      return;
    }

    setBusy(true);
    setError('');
    try {
      const result = await api(`/geocode?q=${encodeURIComponent(address)}`);
      const location = {
        lat: Number(result.lat),
        lon: Number(result.lon),
        city: result.display_name?.split(',')[0]?.trim() || address,
      };
      setSavedCurrentLocation(location);
      setLoc(location);
      setEditing(false);
      setQuery('');
    } catch (locationError) {
      setError(locationError.message);
    } finally {
      setBusy(false);
    }
  }

  return (
    <Card>
      <div className="row">
        <div>
          <h3>Dashboard location</h3>
          <span className="mute">
            {Number.isFinite(loc.lat) && Number.isFinite(loc.lon)
              ? isPlaceLabelUsable(loc.city)
                ? loc.city
                : resolvingName
                  ? 'Finding location name…'
                  : 'Place name unavailable'
              : busy
                ? 'Finding your current location…'
                : 'Location not set'}
          </span>
        </div>
        <button className="btn sm gray" type="button" onClick={() => setEditing((value) => !value)}>
          {editing ? 'Cancel' : 'Edit'}
        </button>
      </div>
      {editing && (
        <div style={{ marginTop: 10 }}>
          <button className="btn sm" type="button" onClick={useDeviceLocation} disabled={busy}>
            {busy ? 'Updating…' : '📍 Use my current location'}
          </button>
          <form onSubmit={searchLocation}>
            <label htmlFor="dashboard-location-search">Or search for a city or address</label>
            <div className="row">
              <input
                id="dashboard-location-search"
                value={query}
                onChange={(event) => setQuery(event.target.value)}
                placeholder="City or address"
                maxLength={300}
              />
              <button className="btn sm" type="submit" disabled={busy}>Set</button>
            </div>
          </form>
        </div>
      )}
      {error && <div className="alert" role="status" style={{ marginTop: 8 }}>{error}</div>}
    </Card>
  );
}
