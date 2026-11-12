import { useContext, useEffect, useState } from 'react';
import { api } from '../api';
import { Ctx } from '../ctx';
import { getCurrentLocation } from '../location';
import LocationField, { hasValidCoordinates, PlaceName } from '../LocationName';
import { isPlaceLabelUsable } from './weatherModel';
import { Card } from '../ui';

const EMPTY_REGION = {
  regionLabel: '',
  locationName: '',
  latitude: '',
  longitude: '',
  radiusKm: '25',
};

export default function Profile() {
  const { user, setUser, logout, toast } = useContext(Ctx);

  const [editing, setEditing] = useState(false);
  const [saving, setSaving] = useState(false);
  const [form, setForm] = useState(() => profileForm(user));

  const [regionForm, setRegionForm] = useState(EMPTY_REGION);
  const [regions, setRegions] = useState([]);
  const [regionsLoading, setRegionsLoading] = useState(false);
  const [regionSaving, setRegionSaving] = useState(false);

  useEffect(() => {
    setForm(profileForm(user));
  }, [user]);

  useEffect(() => {
    if (!user || !['user', 'ngo'].includes(user.role)) return undefined;

    let cancelled = false;
    setRegionsLoading(true);

    api('/me/alert-regions')
      .then((result) => {
        if (!cancelled) {
          setRegions(Array.isArray(result) ? result : []);
        }
      })
      .catch((error) => {
        if (!cancelled) toast(error.message);
      })
      .finally(() => {
        if (!cancelled) setRegionsLoading(false);
      });

    return () => {
      cancelled = true;
    };
  }, [user?.id, user?.role, toast]);

  function updateProfileField(event) {
    const { name, value } = event.target;
    setForm((current) => ({ ...current, [name]: value }));
  }

  function updateRegionField(event) {
    const { name, value } = event.target;
    setRegionForm((current) => ({ ...current, [name]: value }));
  }

  async function useCurrentLocation(target) {
    try {
      const location = await getCurrentLocation();

      if (target === 'profile') {
        setForm((current) => ({
          ...current,
          lat: location.lat.toFixed(6),
          lon: location.lon.toFixed(6),
        }));
      } else {
        setRegionForm((current) => ({
          ...current,
          regionLabel: current.regionLabel || 'My current area',
          locationName: '',
          latitude: location.lat.toFixed(6),
          longitude: location.lon.toFixed(6),
        }));
      }
    } catch (error) {
      toast(error.message);
    }
  }

  async function saveProfile(event) {
    event.preventDefault();
    if (!hasValidCoordinates(form.lat, form.lon)) {
      toast('Search for the NGO base location before saving.');
      return;
    }
    setSaving(true);

    try {
      const updated = await api('/me/profile', 'PUT', {
        name: form.name.trim(),
        org_name: form.orgName.trim(),
        phone: form.phone.trim(),
        lat: Number(form.lat),
        lon: Number(form.lon),
        location_name: form.locationName,
      });

      setUser({ ...user, ...updated });
      setEditing(false);
      toast('NGO profile updated');
    } catch (error) {
      toast(error.message);
    } finally {
      setSaving(false);
    }
  }

  async function addRegion(event) {
    event.preventDefault();
    if (!hasValidCoordinates(regionForm.latitude, regionForm.longitude)) {
      toast('Search for the alert region before saving.');
      return;
    }
    setRegionSaving(true);

    try {
      const saved = await api('/me/alert-regions', 'POST', {
        regionLabel: regionForm.regionLabel.trim(),
        location_name: regionForm.locationName,
        latitude: Number(regionForm.latitude),
        longitude: Number(regionForm.longitude),
        radiusKm: Number(regionForm.radiusKm),
      });

      setRegions((current) => [saved, ...current]);
      setRegionForm({ ...EMPTY_REGION });
      toast('Alert region saved');
    } catch (error) {
      toast(error.message);
    } finally {
      setRegionSaving(false);
    }
  }

  async function removeRegion(regionId) {
    try {
      await api(`/me/alert-regions/${regionId}`, 'DELETE');
      setRegions((current) => current.filter((region) => region.id !== regionId));
      toast('Alert region removed');
    } catch (error) {
      toast(error.message);
    }
  }

  async function retrain() {
    toast('Training… please wait');

    try {
      await api('/admin/retrain', 'POST');
      toast('Models retrained');
    } catch (error) {
      toast(error.message);
    }
  }

  return (
    <>
      <Card>
        <h3>{user.name}</h3>
        <span className="mute">
          {user.email} · {user.role.toUpperCase()}
          {user.org_name ? ` · ${user.org_name}` : ''}
        </span>

        {user.role === 'ngo' && (
          <>
            <div className="mute" style={{ marginTop: 6 }}>
              Contact: {user.phone || 'Not provided'}
              <br />
              Base location:
              {' '}
              {user.lat != null && user.lon != null
                ? <PlaceName
                    latitude={user.lat}
                    longitude={user.lon}
                    locationName={user.location_name}
                  />
                : 'Not set'}
            </div>

            <button
              className="btn sm gray"
              style={{ marginTop: 10 }}
              onClick={() => setEditing((current) => !current)}
            >
              {editing ? 'Cancel editing' : 'Edit NGO profile'}
            </button>
          </>
        )}
      </Card>

      {user.role === 'ngo' && editing && (
        <form className="card" onSubmit={saveProfile}>
          <h3>Edit NGO profile</h3>

          <label htmlFor="ngo-contact-name">Contact name</label>
          <input
            id="ngo-contact-name"
            name="name"
            value={form.name}
            onChange={updateProfileField}
            maxLength="120"
            required
          />

          <label htmlFor="ngo-name">NGO name</label>
          <input
            id="ngo-name"
            name="orgName"
            value={form.orgName}
            onChange={updateProfileField}
            maxLength="160"
            required
          />

          <label htmlFor="ngo-phone">Contact phone</label>
          <input
            id="ngo-phone"
            name="phone"
            type="tel"
            value={form.phone}
            onChange={updateProfileField}
            maxLength="40"
          />

          <LocationField
            label="NGO base location"
            latitude={form.lat}
            longitude={form.lon}
            required
            showCurrentLocation={false}
            onChange={({ latitude, longitude, placeName }) => setForm((current) => ({
              ...current,
              lat: latitude,
              lon: longitude,
              locationName: placeName,
            }))}
          />

          <button
            type="button"
            className="btn sm gray"
            style={{ marginTop: 10 }}
            onClick={() => useCurrentLocation('profile')}
          >
            📍 Use current location
          </button>

          <div className="row" style={{ marginTop: 10 }}>
            <button className="btn" type="submit" disabled={saving}>
              {saving ? 'Saving…' : 'Save profile'}
            </button>
            <button
              className="btn gray"
              type="button"
              onClick={() => setEditing(false)}
              disabled={saving}
            >
              Cancel
            </button>
          </div>
        </form>
      )}

      {['user', 'ngo'].includes(user.role) && (
        <section className="card">
          <h3>Alert regions</h3>
          <p className="mute">
            Add areas where you want to see matching Sachet alerts and NASA
            observations.
          </p>

          <form onSubmit={addRegion}>
            <label htmlFor="region-label">Region name</label>
            <input
              id="region-label"
              name="regionLabel"
              value={regionForm.regionLabel}
              onChange={updateRegionField}
              maxLength="120"
              placeholder="For example, my district"
              required
            />

            <LocationField
              label="Alert region center"
              latitude={regionForm.latitude}
              longitude={regionForm.longitude}
              required
              showCurrentLocation={false}
              onChange={({ latitude, longitude, placeName }) => setRegionForm((current) => ({
                ...current,
                latitude,
                longitude,
                locationName: placeName,
                regionLabel: isPlaceLabelUsable(current.regionLabel)
                  ? current.regionLabel
                  : placeName,
              }))}
            />

            <label htmlFor="region-radius">Radius in kilometres</label>
            <input
              id="region-radius"
              name="radiusKm"
              type="number"
              min="1"
              max="200"
              step="1"
              value={regionForm.radiusKm}
              onChange={updateRegionField}
              required
            />

            <button
              type="button"
              className="btn sm gray"
              style={{ marginTop: 10 }}
              onClick={() => useCurrentLocation('region')}
            >
              📍 Use my current location
            </button>

            <button
              className="btn"
              type="submit"
              style={{ marginTop: 10 }}
              disabled={regionSaving}
            >
              {regionSaving ? 'Saving…' : 'Add alert region'}
            </button>
          </form>

          <h3 style={{ marginTop: 16 }}>Saved regions</h3>

          {regionsLoading && <p className="mute">Loading regions…</p>}

          {!regionsLoading && regions.length === 0 && (
            <p className="mute">You have no saved alert regions.</p>
          )}

          {regions.map((region) => (
            <div
              className="row"
              key={region.id}
              style={{ marginTop: 8 }}
            >
              <div>
                <b>
                  {isPlaceLabelUsable(region.region_label)
                    ? region.region_label
                    : <PlaceName
                        latitude={region.latitude}
                        longitude={region.longitude}
                        locationName={region.location_name}
                        fallback="Alert region"
                      />}
                </b>
                <br />
                <span className="mute">
                  {region.radius_km} km
                </span>
              </div>

              <button
                type="button"
                className="btn sm gray"
                onClick={() => removeRegion(region.id)}
              >
                Remove
              </button>
            </div>
          ))}
        </section>
      )}

      {user.role === 'admin' && (
        <button className="btn gray" onClick={retrain}>
          🔁 Retrain AI models
        </button>
      )}

      <button className="btn out" onClick={logout}>
        Log Out
      </button>
    </>
  );
}

function profileForm(user) {
  return {
    name: user?.name || '',
    orgName: user?.org_name || '',
    phone: user?.phone || '',
    lat: user?.lat == null ? '' : String(user.lat),
    lon: user?.lon == null ? '' : String(user.lon),
    locationName: user?.location_name || '',
  };
}