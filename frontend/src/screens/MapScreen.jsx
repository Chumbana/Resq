import { useContext, useEffect, useRef, useState } from 'react';
import L from 'leaflet';
import 'leaflet/dist/leaflet.css';
import { api, DEMO_MODE } from '../api';
import { Ctx } from '../ctx';
import { SEVC, LBL, hav } from '../helpers';
import { getCurrentLocation } from '../location';
import RiskHospitalMap from './RiskHospitalMap';

function popup(lines, button) {
  const box = document.createElement('div');

  lines.forEach((text, index) => {
    const element = document.createElement(index === 0 ? 'b' : 'div');
    element.textContent = text;
    box.appendChild(element);
  });

  if (button) {
    const element = document.createElement('button');
    element.className = 'btn sm';
    element.style.marginTop = '6px';
    element.textContent = button.label;
    element.onclick = button.onClick;
    box.appendChild(element);
  }

  return box;
}

function ngoPopup(ngo) {
  const identity = ngo.name || `NGO ${ngo.id ?? ngo.ngo_id ?? 'listing'}`;
  const location = ngo.location_name
    ? `Approximate city location: ${ngo.location_name}`
    : 'Approximate city location; street address not provided';
  const stock = Object.entries(
    ngo.stock && typeof ngo.stock === 'object' ? ngo.stock : {},
  )
    .map(([name, amount]) => `${LBL(name)}: ${amount}`)
    .join(' · ');

  return popup([
    identity,
    location,
    'Markers may be visually spread around the city centroid; they are not exact street addresses.',
    stock ? `Stock: ${stock}` : 'Stock: Not reported',
  ]);
}

function scatterNgoCoordinates(map, coordinates, index, count) {
  if (count < 2) return coordinates;

  const angle = index * Math.PI * (3 - Math.sqrt(5));
  const maxFanOutPixels = 48;
  const maxFanOutMeters = 600;
  const distance = Math.min(maxFanOutPixels, 18 + 10 * Math.sqrt(index));
  const metersPerPixel = 156543.03392
    * Math.max(0.1, Math.cos((coordinates[0] * Math.PI) / 180))
    / (2 ** map.getZoom());
  const boundedDistance = Math.min(distance, maxFanOutMeters / metersPerPixel);
  const center = map.project(coordinates, map.getZoom());
  const spread = center.add(L.point(
    Math.cos(angle) * boundedDistance,
    Math.sin(angle) * boundedDistance,
  ));

  return map.unproject(spread, map.getZoom());
}

export default function MapScreen() {
  const { loc, setLoc, toast, user } = useContext(Ctx);
  const element = useRef(null);
  const mapRef = useRef(null);
  const routeRef = useRef(null);

  const [legend, setLegend] = useState('Loading live data…');
  const [ngoBounds, setNgoBounds] = useState(null);
  const [searchText, setSearchText] = useState('');
  const [shelters, setShelters] = useState([]);
  const [routeOptions, setRouteOptions] = useState(null);
  const [activeRoute, setActiveRoute] = useState('fastest');
  const [locating, setLocating] = useState(false);

  function showRoute(route, mode) {
    if (!route || !mapRef.current) return;

    if (routeRef.current) {
      routeRef.current.remove();
    }

    routeRef.current = L.polyline(route.coordinates, {
      color: mode === 'safer' ? '#17a08c' : '#2f80ed',
      weight: 5,
    }).addTo(mapRef.current);

    mapRef.current.fitBounds(routeRef.current.getBounds(), {
      padding: [30, 30],
    });

    setActiveRoute(mode);
  }

  async function getRoute(
    fromLat,
    fromLon,
    toLat,
    toLon,
    label,
    profile = 'driving',
  ) {
    try {
      const result = await api(
        `/route?from_lat=${fromLat}&from_lon=${fromLon}` +
        `&to_lat=${toLat}&to_lon=${toLon}&profile=${profile}`,
      );

      if (!result.fastest || !result.safer) {
        throw new Error('Both route options could not be calculated');
      }

      setRouteOptions({
        ...result,
        label,
        fromLat,
        fromLon,
        toLat,
        toLon,
        profile,
      });

      showRoute(result.fastest, 'fastest');
    } catch (error) {
      toast(error.message);
    }
  }

  function openNavigation() {
    if (!routeOptions) return;

    const params = new URLSearchParams({
      api: '1',
      origin: `${routeOptions.fromLat},${routeOptions.fromLon}`,
      destination: `${routeOptions.toLat},${routeOptions.toLon}`,
      travelmode: routeOptions.profile === 'walking' ? 'walking' : 'driving',
      dir_action: 'navigate',
    });

    window.open(
      `https://www.google.com/maps/dir/?${params.toString()}`,
      '_blank',
      'noopener,noreferrer',
    );
  }

  useEffect(() => {
    let cancelled = false;

    setRouteOptions(null);
    setShelters([]);
    setNgoBounds(null);

    const latitude = loc?.lat ?? 22.5726;
    const longitude = loc?.lon ?? 88.3639;
    const map = L.map(element.current).setView(
      [latitude, longitude],
      loc?.city === 'My location' ? 13 : 6,
    );

    mapRef.current = map;
    const ngoMarkers = [];
    const repositionNgoMarkers = () => {
      ngoMarkers.forEach(({ marker, coordinates, index, count }) => {
        marker.setLatLng(scatterNgoCoordinates(map, coordinates, index, count));
      });
    };
    map.on('zoomend', repositionNgoMarkers);

    L.tileLayer('https://tile.openstreetmap.org/{z}/{x}/{y}.png', {
      maxZoom: 18,
      attribution: '&copy; OpenStreetMap contributors',
    }).addTo(map);

    if (user?.role === 'user' && loc?.city === 'My location') {
      L.circleMarker([latitude, longitude], {
        radius: 9,
        color: '#fff',
        weight: 3,
        fillColor: '#2f80ed',
        fillOpacity: 1,
      })
        .bindPopup(popup(['Your current location']))
        .addTo(map);
    }

    const layers = {
      incidents: L.layerGroup(),
      ngos: L.layerGroup(),
      nasa: L.layerGroup(),
      fires: L.layerGroup(),
    };

    L.control.layers(null, {
      '🚨 Incidents': layers.incidents,
      '🏥 NGOs': layers.ngos,
      '🌍 NASA events': layers.nasa,
      '🔥 Fires (FIRMS)': layers.fires,
    }).addTo(map);

    Object.values(layers).forEach((layer) => layer.addTo(map));

    const shelterRequest = user?.role === 'user'
      ? api(`/shelters?lat=${latitude}&lon=${longitude}&km=50`)
      : Promise.resolve([]);

    Promise.all([api('/map'), shelterRequest])
      .then(([result, safePlaces]) => {
        if (cancelled) return;

        const data = {
          incidents: Array.isArray(result?.incidents) ? result.incidents : [],
          ngos: Array.isArray(result?.ngos) ? result.ngos : [],
          events: Array.isArray(result?.events) ? result.events : [],
          fires: Array.isArray(result?.fires) ? result.fires : [],
        };

        setShelters(Array.isArray(safePlaces) ? safePlaces : []);

        const addMarker = (coordinates, options, content, layer) => {
          L.circleMarker(coordinates, options)
            .bindPopup(content)
            .addTo(layer);
        };

        data.incidents.forEach((incident) => {
          addMarker(
            [incident.lat, incident.lon],
            {
              radius: 7 + Math.min(10, (incident.people_affected || 0) / 60),
              color: '#fff',
              weight: 1.5,
              fillColor: SEVC[incident.severity] || '#888',
              fillOpacity: 0.9,
            },
            popup([
              incident.title,
              `${incident.severity} · ${incident.people_affected} people`,
              `Status: ${LBL(incident.status)}`,
            ]),
            layers.incidents,
          );
        });

        const ngoLocations = new Map();
        let locatedNgoCount = 0;
        data.ngos.forEach((ngo) => {
          if (ngo.lat === null || ngo.lat === undefined || String(ngo.lat).trim() === ''
              || ngo.lon === null || ngo.lon === undefined || String(ngo.lon).trim() === '') return;
          const lat = Number(ngo.lat);
          const lon = Number(ngo.lon);
          if (!Number.isFinite(lat) || !Number.isFinite(lon)
              || lat < -90 || lat > 90 || lon < -180 || lon > 180) return;
          const key = `${lat.toFixed(5)},${lon.toFixed(5)}`;
          if (!ngoLocations.has(key)) ngoLocations.set(key, { coordinates: [lat, lon], ngos: [] });
          ngoLocations.get(key).ngos.push(ngo);
          locatedNgoCount++;
        });

        ngoLocations.forEach(({ coordinates, ngos }) => {
          const sortedNgos = [...ngos].sort((first, second) => {
            const orderKey = (ngo) => [
              ngo.id ?? ngo.ngo_id ?? '',
              ngo.name ?? '',
              ngo.location_name ?? '',
              JSON.stringify(
                ngo.stock && typeof ngo.stock === 'object' ? ngo.stock : {},
              ),
            ].map(String).join('\u0000');
            const firstKey = orderKey(first);
            const secondKey = orderKey(second);
            return firstKey < secondKey ? -1 : firstKey > secondKey ? 1 : 0;
          });

          sortedNgos.forEach((ngo, index) => {
            const marker = L.circleMarker(
              scatterNgoCoordinates(map, coordinates, index, sortedNgos.length),
              {
                radius: 8,
                color: '#fff',
                weight: 2,
                fillColor: '#17a08c',
                fillOpacity: 1,
              },
            )
              .bindPopup(ngoPopup(ngo))
              .addTo(layers.ngos);
            ngoMarkers.push({
              marker,
              coordinates,
              index,
              count: sortedNgos.length,
            });
          });

        });

        data.events.forEach((event) => {
          addMarker(
            [event.lat, event.lon],
            {
              radius: 8,
              color: '#fff',
              weight: 2,
              fillColor: '#f5a524',
              fillOpacity: 1,
            },
            popup([event.title, event.category]),
            layers.nasa,
          );
        });

        const canvas = L.canvas({ padding: 0.5 });

        data.fires.forEach((fire) => {
          L.circleMarker([fire[0], fire[1]], {
            renderer: canvas,
            radius: 3,
            weight: 0,
            fillColor: '#e5484d',
            fillOpacity: 0.7,
          }).addTo(layers.fires);
        });

        setNgoBounds(ngoLocations.size
          ? L.latLngBounds([...ngoLocations.values()].map(({ coordinates }) => coordinates))
          : null);

        setLegend(
          `${data.incidents.length} incidents · ` +
          `${locatedNgoCount} NGOs across ${ngoLocations.size} approximate city points · ` +
          'same-city markers are visually spread for visibility · ' +
          `${data.ngos.length - locatedNgoCount} without map coordinates · ` +
          `${safePlaces.length} open safe areas · ` +
          `${data.events.length} NASA events · ` +
          `${data.fires.length} fire hotspots` +
          (DEMO_MODE
            ? ' — preview only; live data is not connected'
            : ''),
        );
      })
      .catch((error) => {
        if (!cancelled) toast(error.message);
      });

    return () => {
      cancelled = true;
      map.remove();
      mapRef.current = null;
    };
  }, [loc?.lat, loc?.lon, loc?.city, user?.id, user?.role, toast]);

  async function locate() {
    setLocating(true);

    try {
      const origin = await getCurrentLocation();

      setLoc((current) => ({
        ...current,
        ...origin,
        city: 'My location',
      }));

      const nearbyShelters = await api(
        `/shelters?lat=${origin.lat}&lon=${origin.lon}&km=50`,
      );

      if (!Array.isArray(nearbyShelters)) {
        throw new Error('Nearby safe areas could not be loaded');
      }

      setShelters(nearbyShelters);

      const nearest = nearbyShelters.reduce((closest, shelter) => (
        !closest
          || hav(origin.lat, origin.lon, shelter.lat, shelter.lon)
            < hav(origin.lat, origin.lon, closest.lat, closest.lon)
          ? shelter
          : closest
      ), null);

      if (!nearest) {
        toast('No open safe areas found within 50 km');
        return;
      }

      await getRoute(
        origin.lat,
        origin.lon,
        nearest.lat,
        nearest.lon,
        `My location → ${nearest.name}`,
        'walking',
      );
    } catch (error) {
      toast(error.message);
    } finally {
      setLocating(false);
    }
  }

  async function search(event) {
    event.preventDefault();

    try {
      const result = await api(
        `/geocode?q=${encodeURIComponent(searchText)}`,
      );

      mapRef.current.setView([result.lat, result.lon], 12);

      L.circleMarker([result.lat, result.lon], {
        radius: 9,
        color: '#2f80ed',
        fillColor: '#2f80ed',
        fillOpacity: 0.4,
      })
        .bindPopup(popup([result.display_name]))
        .addTo(mapRef.current)
        .openPopup();
    } catch (error) {
      toast(error.message);
    }
  }

  return (
    <>
      <div className="card" style={{ padding: 8 }}>
        <form className="row" onSubmit={search}>
          <input
            value={searchText}
            onChange={(event) => setSearchText(event.target.value)}
            placeholder="Search address or place…"
            required
          />
          <button className="btn sm">Go</button>
        </form>
      </div>

      {user?.role === 'user' && (
        <div className="card">
          <h3>Reach a safe area</h3>
          <p className="mute">
            Find an open shelter and get directions from your location.
            Confirm that a shelter is open before travelling.
          </p>
          <button
            className="btn sm gray"
            onClick={locate}
            disabled={locating}
          >
            {locating ? 'Finding nearby safe area…' : '📍 Use my location'}
          </button>

          {shelters.length > 0
            ? shelters.slice(0, 8).map((shelter) => (
                <div className="row" key={shelter.id} style={{ marginTop: 8 }}>
                  <div>
                    <b>{shelter.name}</b>
                    <br />
                    <span className="mute">
                      {shelter.distance_km} km · {shelter.available_capacity} places
                      <br />
                      {shelter.source}
                    </span>
                  </div>
                  <div className="row">
                    <button
                      className="btn sm"
                      onClick={() => getRoute(
                        loc.lat,
                        loc.lon,
                        shelter.lat,
                        shelter.lon,
                        `${loc.city || 'Your location'} → ${shelter.name}`,
                        'walking',
                      )}
                    >
                      Walking route
                    </button>
                    <button
                      className="btn sm gray"
                      onClick={() => getRoute(
                        loc.lat,
                        loc.lon,
                        shelter.lat,
                        shelter.lon,
                        `${loc.city || 'Your location'} → ${shelter.name}`,
                        'driving',
                      )}
                    >
                      Vehicle route
                    </button>
                  </div>
                </div>
              ))
            : <p className="mute">No open shelters found nearby.</p>}
        </div>
      )}

      <div
        ref={element}
        id="map"
        style={{
          height: '60vh',
          minHeight: 300,
          borderRadius: 12,
          border: '1px solid var(--line)',
        }}
      />

      {ngoBounds && (
        <div className="row" style={{ justifyContent: 'flex-end' }}>
          <button
            className="btn sm gray"
            onClick={() => {
              if (mapRef.current) {
                mapRef.current.fitBounds(ngoBounds, {
                  padding: [24, 24],
                  maxZoom: 5,
                });
              }
            }}
          >
            View all NGO locations
          </button>
        </div>
      )}


      <div className="mute" id="maplegend">{legend}</div>

      {/* Map-free historical risk and nearby hospital reference view */}
      <RiskHospitalMap />

      {routeOptions && (
        <div className="card">
          <h3>Route options</h3>
          <p className="mute">{routeOptions.label}</p>

          <div className="row" style={{ marginBottom: 8 }}>
            <button
              className={`btn sm ${routeOptions.profile === 'walking' ? '' : 'gray'}`}
              onClick={() => getRoute(
                routeOptions.fromLat,
                routeOptions.fromLon,
                routeOptions.toLat,
                routeOptions.toLon,
                routeOptions.label,
                'walking',
              )}
            >
              🚶 Walking
            </button>

            <button
              className={`btn sm ${routeOptions.profile === 'driving' ? '' : 'gray'}`}
              onClick={() => getRoute(
                routeOptions.fromLat,
                routeOptions.fromLon,
                routeOptions.toLat,
                routeOptions.toLon,
                routeOptions.label,
                'driving',
              )}
            >
              🚗 Vehicle
            </button>

            <button className="btn sm" onClick={openNavigation}>
              ▶ Start navigation
            </button>
          </div>

          <div className="row">
            <button
              className={`btn sm ${activeRoute === 'fastest' ? '' : 'gray'}`}
              onClick={() => showRoute(routeOptions.fastest, 'fastest')}
            >
              Fastest · {routeOptions.fastest.distance_km} km ·{' '}
              {routeOptions.fastest.duration_min} min
            </button>

            <button
              className={`btn sm ${activeRoute === 'safer' ? '' : 'gray'}`}
              onClick={() => showRoute(routeOptions.safer, 'safer')}
            >
              Safer route · {routeOptions.safer.distance_km} km ·{' '}
              {routeOptions.safer.duration_min} min
            </button>
          </div>

          <p className="mute">
            Routes use road-map data and reported hazards. Verify conditions
            locally; neither route is guaranteed safe.
          </p>
        </div>
      )}
    </>
  );
}