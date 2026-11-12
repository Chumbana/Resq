import { useContext, useEffect, useMemo, useRef, useState } from 'react';
import { api } from '../api';
import { Ctx } from '../ctx';
import { getCurrentLocation, setSavedCurrentLocation } from '../location';
import { forecastDayLabel, formatForecastDate } from '../helpers';
import {
  alertStatus,
  displayPlaceLabel,
  getForecastDays,
  getHourlyForecast,
  getMatchingAlerts,
  isPlaceLabelUsable,
  rainfallCategory,
  reversePlaceName,
  safeSourceUrl,
} from './weatherModel';

const PLACES_KEY = 'resq_weather_places';
const CACHE_PREFIX = 'resq_weather_cache_';
const WEATHER_SOURCE = 'https://open-meteo.com/';
const ALERT_SOURCE = 'https://sachet.ndma.gov.in/';

function validLocation(location) {
  return location?.lat != null
    && location?.lon != null
    && Number.isFinite(Number(location.lat))
    && Number(location.lat) >= -90
    && Number(location.lat) <= 90
    && Number.isFinite(Number(location?.lon))
    && Number(location.lon) >= -180
    && Number(location.lon) <= 180;
}

function locationKey(location) {
  return `${Number(location.lat).toFixed(4)}_${Number(location.lon).toFixed(4)}`;
}

function readPlaces() {
  try {
    const stored = JSON.parse(localStorage.getItem(PLACES_KEY) || '[]');
    return Array.isArray(stored)
      ? stored.filter((place) => validLocation(place) && typeof place.city === 'string')
      : [];
  } catch {
    return [];
  }
}

function updateSavedPlaceLabel(location, city) {
  const places = readPlaces();
  let changed = false;
  const updatedPlaces = places.map((place) => {
    if (!matchPlace(place, location) || place.city === city) return place;
    changed = true;
    return { ...place, city };
  });
  if (changed) {
    try {
      localStorage.setItem(PLACES_KEY, JSON.stringify(updatedPlaces));
    } catch {
      // The active location can still be named when saved-place storage is unavailable.
    }
  }
  return updatedPlaces;
}

function readCachedForecast(location) {
  try {
    const cached = JSON.parse(localStorage.getItem(CACHE_PREFIX + locationKey(location)) || 'null');
    if (cached?.data && cached.data.available !== false) return cached;
  } catch {
    // A malformed cache should not block a live request.
  }
  return null;
}

function receivedAt(data) {
  return data?.fetched_at || data?.updated_at || new Date().toISOString();
}

function formatUpdatedAt(value) {
  if (!value) return 'Update time unavailable';
  const date = new Date(value);
  return Number.isNaN(date.getTime())
    ? 'Update time unavailable'
    : new Intl.DateTimeFormat(undefined, { dateStyle: 'medium', timeStyle: 'short' }).format(date);
}

function formatTime(value) {
  if (!value) return 'Time unavailable';
  const date = new Date(value);
  return Number.isNaN(date.getTime())
    ? String(value)
    : new Intl.DateTimeFormat(undefined, { hour: 'numeric', minute: '2-digit' }).format(date);
}

function reading(value, unit = '') {
  return value == null || value === '' ? '—' : `${value}${unit}`;
}

function currentValue(weather, names) {
  for (const name of names) {
    const value = weather?.current?.[name] ?? weather?.[name];
    if (value != null && value !== '') return value;
  }
  return null;
}

function matchPlace(a, b) {
  return validLocation(a) && validLocation(b)
    && Number(a.lat).toFixed(4) === Number(b.lat).toFixed(4)
    && Number(a.lon).toFixed(4) === Number(b.lon).toFixed(4);
}

function RainfallGuide({ probability, amount }) {
  const category = rainfallCategory({
    precipitation_probability: probability,
    precipitation_mm: amount,
  });
  const categoryClass = category
    ? category.toLowerCase().replaceAll(' ', '-')
    : 'unavailable';
  const details = [
    probability != null ? `chance ${probability}%` : '',
    amount != null ? `${amount} mm` : '',
  ].filter(Boolean);

  return (
    <span className={`weather-rain-guidance weather-rain-${categoryClass}`}>
      Forecast guidance · {category || 'rainfall data unavailable'} · not an official warning
      {details.length ? ` · ${details.join(' · ')}` : ''}
    </span>
  );
}

function WeatherCard({ weather, state, onRefresh }) {
  const current = weather?.current || weather;
  const days = getForecastDays(weather).slice(0, 7);
  const available = weather && weather.available !== false;
  const condition = currentValue(weather, ['condition', 'weather_description', 'summary']);
  const temp = currentValue(weather, ['temp', 'temperature', 'temperature_2m', 'temp_c']);
  const feelsLike = currentValue(weather, ['feels_like', 'apparent_temperature']);
  const humidity = currentValue(weather, ['humidity', 'relative_humidity_2m']);
  const wind = currentValue(weather, ['wind', 'wind_speed', 'wind_speed_10m']);
  const precipitation = currentValue(weather, ['precipitation', 'precipitation_mm', 'rain_mm']);
  const source = weather?.source || 'Open-Meteo';
  const sourceUrl = safeSourceUrl(weather?.source_url, WEATHER_SOURCE);

  if (!state.loading && !weather && !state.error) {
    return (
      <section className="weather-panel weather-current-panel" aria-labelledby="weather-current-title">
        <div className="weather-section-heading">
          <div><span className="weather-kicker">LOCAL CONDITIONS</span><h2 id="weather-current-title">Current weather</h2></div>
          <button type="button" className="btn sm gray" onClick={onRefresh}>Refresh</button>
        </div>
        <p className="mute">Choose a location to load the forecast.</p>
      </section>
    );
  }

  return (
    <section className="weather-panel weather-current-panel" aria-labelledby="weather-current-title">
      <div className="weather-section-heading">
        <div><span className="weather-kicker">LOCAL CONDITIONS</span><h2 id="weather-current-title">Current weather</h2></div>
        <button type="button" className="btn sm gray" onClick={onRefresh} disabled={state.loading}>
          {state.loading ? 'Updating…' : 'Refresh'}
        </button>
      </div>

      {state.loading && !weather && <p className="weather-inline-status" role="status">Loading forecast…</p>}
      {state.error && (
        <div className={weather ? 'weather-stale-note' : 'alert'} role="status">
          {weather
            ? `Refresh failed. Showing the last successful forecast from ${formatUpdatedAt(state.fetchedAt)}.`
            : `Weather data is unavailable: ${state.error}`}
        </div>
      )}
      {!state.loading && !available && (
        <div className="weather-stale-note" role="status">
          Forecast data is currently unavailable from {source}.
        </div>
      )}
      {available && weather && (
        <>
          {(state.stale || weather.stale) && (
            <div className="weather-stale-note" role="status">
              Showing stale weather data · last updated {formatUpdatedAt(state.fetchedAt || weather.fetched_at)}.
            </div>
          )}
          <div className="weather-current">
            <div>
              <span className="weather-condition">{condition || 'Conditions not reported'}</span>
              <strong className="weather-temperature">{reading(temp, temp == null ? '' : '°C')}</strong>
              {feelsLike != null && <span className="weather-feels-like">Feels like {reading(feelsLike, '°C')}</span>}
            </div>
            <dl className="weather-current-stats">
              <div><dt>Humidity</dt><dd>{reading(humidity, humidity == null ? '' : '%')}</dd></div>
              <div><dt>Wind</dt><dd>{reading(wind, wind == null ? '' : ' km/h')}</dd></div>
              <div><dt>Precipitation</dt><dd>{reading(precipitation, precipitation == null ? '' : ' mm')}</dd></div>
            </dl>
          </div>
          <p className="weather-attribution">
            Weather data: <a href={sourceUrl} target="_blank" rel="noreferrer">{source}</a>
            {' · '}Last updated {formatUpdatedAt(state.fetchedAt || weather.fetched_at)}
          </p>
          {!current && <p className="mute">Current conditions were not included in the latest response.</p>}
        </>
      )}
    </section>
  );
}

function HourlyForecast({ weather }) {
  const hours = getHourlyForecast(weather).slice(0, 24);
  return (
    <section className="weather-panel" aria-labelledby="weather-hourly-title">
      <div className="weather-section-heading">
        <div><span className="weather-kicker">NEXT HOURS</span><h2 id="weather-hourly-title">Hourly forecast</h2></div>
        <span className="mute">Forecast information</span>
      </div>
      {hours.length ? (
        <div className="weather-hourly" aria-label="Hourly forecast">
          {hours.map((hour, index) => (
            <article className="weather-hour" key={`${hour.time || 'hour'}-${index}`}>
              <time className="weather-hour-time" dateTime={hour.time || undefined}>{formatTime(hour.time)}</time>
              <strong>{reading(hour.temperature, hour.temperature == null ? '' : '°C')}</strong>
              <span>{hour.condition || 'Condition unavailable'}</span>
              <RainfallGuide
                probability={hour.precipitation_probability}
                amount={hour.precipitation_mm}
              />
            </article>
          ))}
        </div>
      ) : (
        <p className="mute">Hourly forecast is not available for this location.</p>
      )}
    </section>
  );
}

function DailyForecast({ weather }) {
  const days = getForecastDays(weather);
  return (
    <section className="weather-panel" aria-labelledby="weather-daily-title">
      <div className="weather-section-heading">
        <div><span className="weather-kicker">OUTLOOK</span><h2 id="weather-daily-title">7-day forecast</h2></div>
        <span className="mute">Informational · not an official warning</span>
      </div>
      {days.length ? (
        <div className="weather-days">
          {days.map((day, index) => {
            const date = day.date || day.day;
            return (
              <article className="weather-day" key={`${date || 'day'}-${index}`}>
                <div className="weather-day-heading">
                  <strong>{forecastDayLabel(date)}</strong>
                  {formatForecastDate(date) && <time dateTime={date}>{formatForecastDate(date)}</time>}
                </div>
                <p className="weather-day-condition">{day.condition || 'Condition unavailable'}</p>
                <p className="weather-day-temperatures">
                  {reading(day.max, day.max == null ? '' : '°')} <span>/</span> {reading(day.min, day.min == null ? '' : '°')}
                </p>
                <RainfallGuide
                  probability={day.precipitation_probability}
                  amount={day.precipitation_mm}
                />
              </article>
            );
          })}
        </div>
      ) : (
        <p className="mute">Daily forecast is not available for this location.</p>
      )}
      <p className="weather-forecast-disclaimer">Rainfall amounts and probabilities are forecast guidance only; they are not official warnings.</p>
    </section>
  );
}

function OfficialAlerts({ state, onRefresh }) {
  const payload = state.data;
  const alerts = getMatchingAlerts(payload);
  const source = payload?.source || 'Official CAP alerts';
  const sourceUrl = safeSourceUrl(payload?.source_url, ALERT_SOURCE);
  return (
    <section className="weather-alert-panel" aria-labelledby="weather-alerts-title">
      <div className="weather-section-heading">
        <div>
          <span className="weather-kicker">OFFICIAL CAP FEED</span>
          <h2 id="weather-alerts-title">Nearby official alerts</h2>
        </div>
        <button type="button" className="btn sm gray" onClick={onRefresh} disabled={state.loading}>
          {state.loading ? 'Checking…' : 'Refresh alerts'}
        </button>
      </div>
      <p className="weather-alert-intro">
        Official warning information is separate from the weather forecast. A missing match does not mean conditions are safe.
      </p>
      {state.loading && !payload && <p className="weather-inline-status" role="status">Checking the official CAP feed…</p>}
      {state.error && (
        <div className="weather-source-error" role="status">
          Official alerts are unavailable right now. The weather forecast can still be viewed independently.
          <span>{state.error}</span>
        </div>
      )}
      {payload && (
        <>
          {(payload.stale || state.stale) && (
            <div className="weather-stale-note" role="status">
              Alert feed is stale{payload.updated_at ? ` · last updated ${formatUpdatedAt(payload.updated_at)}` : ''}.
              {payload.note ? ` ${payload.note}` : ''}
            </div>
          )}
          {!state.error && payload.note && !payload.stale && <p className="weather-inline-status">{payload.note}</p>}
          {alerts.length ? (
            <div className="weather-alert-list">
              {alerts.map((alert, index) => {
                const status = alertStatus(alert);
                const alertUrl = safeSourceUrl(alert.source_url, sourceUrl);
                return (
                  <article className="weather-alert-card" key={`${alert.sent_at || 'alert'}-${index}`}>
                    <div className="weather-alert-card-heading">
                      <div>
                        <span className={`weather-alert-status ${status === 'Active' ? 'is-active' : ''}`}>{status}</span>
                        <h3>{alert.headline || alert.event || 'Official alert'}</h3>
                      </div>
                      <span className="weather-alert-severity">{alert.severity || 'Severity not specified'}</span>
                    </div>
                    <dl className="weather-alert-details">
                      <div><dt>Event</dt><dd>{alert.event || 'Not specified'}</dd></div>
                      <div><dt>Urgency</dt><dd>{alert.urgency || 'Not specified'}</dd></div>
                      <div><dt>Issuer</dt><dd>{alert.issuer || alert.sender || 'Not specified'}</dd></div>
                      <div><dt>CAP status</dt><dd>{alert.status || alert.message_type || alert.messageType || 'Not reported'}</dd></div>
                      <div><dt>Areas</dt><dd>{Array.isArray(alert.areas) ? alert.areas.join(', ') : alert.areas || 'Not specified'}</dd></div>
                      {alert.sent_at && <div><dt>Issued</dt><dd>{formatUpdatedAt(alert.sent_at)}</dd></div>}
                      {alert.expires_at && <div><dt>Expires</dt><dd>{formatUpdatedAt(alert.expires_at)}</dd></div>}
                    </dl>
                    {alert.description && <p className="weather-alert-description">{alert.description}</p>}
                    {alert.instruction && <p className="weather-alert-instruction"><strong>Instructions</strong><br />{alert.instruction}</p>}
                    {alert.approximate_match && (
                      <p className="weather-match-caveat">Approximate location match — confirm the affected area in the official alert.</p>
                    )}
                    <p className="weather-attribution">Source: {alert.issuer || alert.sender || source} · <a href={alertUrl} target="_blank" rel="noreferrer">View official alert</a></p>
                  </article>
                );
              })}
            </div>
          ) : !state.error && (
            <p className="weather-inline-status">
              No matching official alerts were returned for this location
              {payload.updated_at ? ` · checked ${formatUpdatedAt(payload.updated_at)}` : ''}.
            </p>
          )}
          <p className="weather-attribution">
            Feed: <a href={sourceUrl} target="_blank" rel="noreferrer">{source}</a>
            {payload.updated_at ? ` · Updated ${formatUpdatedAt(payload.updated_at)}` : ''}
          </p>
        </>
      )}
    </section>
  );
}

export default function WeatherOutlook() {
  const { go, loc, setLoc, toast } = useContext(Ctx);
  const [places, setPlaces] = useState(readPlaces);
  const [query, setQuery] = useState('');
  const [placeError, setPlaceError] = useState('');
  const [placeBusy, setPlaceBusy] = useState(false);
  const [refreshKey, setRefreshKey] = useState(0);
  const hasLocation = validLocation(loc);
  const currentLocationRef = useRef(loc);
  currentLocationRef.current = loc;
  const activeFallback = typeof loc.city === 'string' && loc.city.trim().toLowerCase() === 'current location'
    ? 'Current location'
    : 'Saved location';
  const activePlace = hasLocation ? displayPlaceLabel(loc.city, activeFallback) : 'Location not set';
  const favorite = places.some((place) => matchPlace(place, loc));
  const key = useMemo(() => hasLocation ? locationKey(loc) : '', [hasLocation, loc.lat, loc.lon]);
  const [weatherState, setWeatherState] = useState({ data: null, error: '', loading: false, stale: false, fetchedAt: '' });
  const [alertState, setAlertState] = useState({ data: null, error: '', loading: false, stale: false });

  useEffect(() => {
    if (!hasLocation || isPlaceLabelUsable(loc.city)) return undefined;

    let active = true;
    const lat = Number(loc.lat);
    const lon = Number(loc.lon);
    const requestLocation = { lat, lon };
    const requestKey = locationKey(requestLocation);
    const params = new URLSearchParams({ lat: String(lat), lon: String(lon) });

    api(`/reverse?${params.toString()}`)
      .then((result) => {
        const currentLocation = currentLocationRef.current;
        if (!active
          || !validLocation(currentLocation)
          || locationKey(currentLocation) !== requestKey
          || isPlaceLabelUsable(currentLocation.city)) return;
        const city = reversePlaceName(result);
        if (!city) {
          setPlaceError('Place name unavailable. Weather is still using the saved location.');
          return;
        }

        const namedLocation = { ...currentLocation, city };
        setPlaces(updateSavedPlaceLabel(requestLocation, city));
        setSavedCurrentLocation(namedLocation);
        setLoc(namedLocation);
      })
      .catch(() => {
        const currentLocation = currentLocationRef.current;
        if (active
          && validLocation(currentLocation)
          && locationKey(currentLocation) === requestKey
          && !isPlaceLabelUsable(currentLocation.city)) {
          setPlaceError('Place name unavailable. Weather is still using the saved location.');
        }
      });

    return () => { active = false; };
  }, [hasLocation, loc.lat, loc.lon, loc.city, setLoc]);

  useEffect(() => {
    if (!hasLocation) {
      setWeatherState({ data: null, error: '', loading: false, stale: false, fetchedAt: '' });
      setAlertState({ data: null, error: '', loading: false, stale: false });
      return undefined;
    }

    let active = true;
    const cached = readCachedForecast(loc);
    setWeatherState({
      data: cached?.data || null,
      error: '',
      loading: true,
      stale: Boolean(cached),
      fetchedAt: cached?.fetchedAt || cached?.data?.fetched_at || '',
    });
    setAlertState({
      data: null,
      error: '',
      loading: true,
      stale: false,
    });

    const params = new URLSearchParams({
      lat: String(loc.lat),
      lon: String(loc.lon),
      city: loc.city || 'Current location',
    });
    api(`/weather?${params.toString()}`)
      .then((data) => {
        if (!active) return;
        if (data?.available === false) {
          setWeatherState(cached
            ? {
                data: cached.data,
                error: 'The live weather source is currently unavailable.',
                loading: false,
                stale: true,
                fetchedAt: cached.fetchedAt || cached.data.fetched_at || '',
              }
            : { data, error: '', loading: false, stale: false, fetchedAt: receivedAt(data) });
          return;
        }
        const fetchedAt = receivedAt(data);
        const stale = Boolean(data?.stale);
        if (data && data.available !== false && Object.keys(data).length) {
          try {
            localStorage.setItem(CACHE_PREFIX + key, JSON.stringify({ data, fetchedAt }));
          } catch {
            // Weather remains usable if browser storage is full or disabled.
          }
        }
        setWeatherState({ data, error: '', loading: false, stale, fetchedAt });
      })
      .catch((error) => {
        if (active) setWeatherState((previous) => ({
          ...previous,
          error: error.message,
          loading: false,
          stale: Boolean(previous.data),
        }));
      });

    api('/sachet/alerts/nearby', 'POST', {
      latitude: Number(loc.lat),
      longitude: Number(loc.lon),
    })
      .then((data) => {
        if (active) setAlertState({
          data,
          error: '',
          loading: false,
          stale: Boolean(data?.stale),
        });
      })
      .catch((error) => {
        if (active) setAlertState((previous) => ({
          ...previous,
          error: error.message,
          loading: false,
          stale: Boolean(previous.data?.stale),
        }));
      });

    return () => { active = false; };
  }, [hasLocation, loc.lat, loc.lon, loc.city, key, refreshKey]);

  function activatePlace(place) {
    const next = { lat: Number(place.lat), lon: Number(place.lon), city: place.city };
    setSavedCurrentLocation(next);
    setLoc(next);
    toast?.(`Weather location set to ${displayPlaceLabel(next.city)}.`);
  }

  async function searchPlace(event) {
    event.preventDefault();
    const term = query.trim();
    if (!term) {
      setPlaceError('Enter a city or address to search.');
      return;
    }
    setPlaceBusy(true);
    setPlaceError('');
    try {
      const result = await api(`/geocode?q=${encodeURIComponent(term)}`);
      const next = {
        lat: Number(result?.lat),
        lon: Number(result?.lon),
        city: result?.display_name?.split(',')[0]?.trim() || term,
      };
      if (!validLocation(next)) throw new Error('No valid location was returned. Try another place name.');
      setSavedCurrentLocation(next);
      setLoc(next);
      setQuery('');
      toast?.(`Weather location set to ${displayPlaceLabel(next.city)}.`);
    } catch (error) {
      setPlaceError(error.message);
    } finally {
      setPlaceBusy(false);
    }
  }

  async function useDeviceLocation() {
    setPlaceBusy(true);
    setPlaceError('');
    try {
      const location = await getCurrentLocation({ forceCurrent: true });
      const next = { ...location, city: 'Current location' };
      setSavedCurrentLocation(next);
      setLoc(next);
      toast?.('Weather location updated.');
    } catch (error) {
      setPlaceError(error.message);
    } finally {
      setPlaceBusy(false);
    }
  }

  function toggleFavorite() {
    if (!hasLocation) return;
    const next = favorite
      ? places.filter((place) => !matchPlace(place, loc))
      : [...places, { lat: Number(loc.lat), lon: Number(loc.lon), city: activePlace }];
    setPlaces(next);
    try {
      localStorage.setItem(PLACES_KEY, JSON.stringify(next));
    } catch {
      setPlaceError('Saved places could not be stored in this browser.');
    }
  }

  function refreshAll() {
    if (hasLocation) setRefreshKey((value) => value + 1);
  }

  return (
    <section className="weather-page">
      <button type="button" className="btn sm out weather-back" onClick={() => go('home')}>← Back</button>
      <header className="weather-page-heading">
        <div>
          <span className="weather-kicker">RESQ FIELD CONDITIONS</span>
          <h1>Weather &amp; alerts</h1>
          <p>Local forecast guidance and official alerts, clearly distinguished.</p>
        </div>
        <span className="weather-page-mark" aria-hidden="true">☁</span>
      </header>

      <section className="weather-location-panel" aria-labelledby="weather-location-title">
        <div className="weather-section-heading">
          <div><span className="weather-kicker">ACTIVE PLACE</span><h2 id="weather-location-title">{activePlace}</h2></div>
          {hasLocation && <button type="button" className="btn sm gray" onClick={toggleFavorite}>{favorite ? 'Remove saved place' : 'Save place'}</button>}
        </div>
        {places.length > 0 && (
          <label className="weather-saved-picker">
            Saved places
            <select
              value=""
              onChange={(event) => {
                const place = places[Number(event.target.value)];
                if (place) activatePlace(place);
              }}
            >
              <option value="" disabled>Switch to a saved place…</option>
              {places.map((place, index) => {
                const fallback = typeof place.city === 'string' && place.city.trim().toLowerCase() === 'current location'
                  ? 'Current location'
                  : 'Saved location';
                return (
                  <option key={`${locationKey(place)}-${index}`} value={index}>
                    {displayPlaceLabel(place.city, fallback)}
                  </option>
                );
              })}
            </select>
          </label>
        )}
        <div className="weather-location-actions">
          <form className="weather-place-search" onSubmit={searchPlace}>
            <label htmlFor="weather-place-query">Search for a place</label>
            <div className="weather-search-row">
              <input
                id="weather-place-query"
                value={query}
                onChange={(event) => setQuery(event.target.value)}
                placeholder="City or address"
                maxLength={300}
              />
              <button type="submit" className="btn sm" disabled={placeBusy}>{placeBusy ? 'Searching…' : 'Search'}</button>
            </div>
          </form>
          <button type="button" className="btn sm gray weather-current-location" onClick={useDeviceLocation} disabled={placeBusy}>
            {placeBusy ? 'Updating…' : 'Use current location'}
          </button>
        </div>
        {placeError && <p className="alert weather-place-error" role="status">{placeError}</p>}
        {!hasLocation && <p className="weather-inline-status">Set a place to load weather and nearby official alerts.</p>}
      </section>

      <WeatherCard weather={weatherState.data} state={weatherState} onRefresh={refreshAll} />
      {hasLocation ? (
        <>
          <OfficialAlerts state={alertState} onRefresh={refreshAll} />
          <HourlyForecast weather={weatherState.data} />
          <DailyForecast weather={weatherState.data} />
        </>
      ) : (
        <section className="weather-alert-panel">
          <div className="weather-section-heading">
            <div><span className="weather-kicker">OFFICIAL CAP FEED</span><h2>Nearby official alerts</h2></div>
          </div>
          <p className="mute">Choose a location to check for nearby alerts.</p>
        </section>
      )}

      <footer className="weather-sources">
        <span>Weather forecast: <a href={WEATHER_SOURCE} target="_blank" rel="noreferrer">Open-Meteo</a></span>
        <span>Official CAP alerts: <a href={ALERT_SOURCE} target="_blank" rel="noreferrer">NDMA SACHET</a></span>
        <span>Forecast information is not an official warning.</span>
      </footer>
    </section>
  );
}
