import assert from 'node:assert/strict';
import { test } from 'node:test';
import {
  alertStatus,
  displayPlaceLabel,
  getForecastDays,
  getHourlyForecast,
  getMatchingAlerts,
  hasValidCoordinates,
  isPlaceLabelUsable,
  rainfallCategory,
  reversePlaceName,
  safeSourceUrl,
} from './weatherModel.js';

test('reads the confirmed weather and CAP feed response fields without manufacturing entries', () => {
  const forecast = [{ day: 'Mon', date: '2026-11-02', max: 24, min: 18 }];
  const hourly = [{ time: '2026-11-02T09:00', temperature: 22 }];
  const matches = [{ sender: 'District authority', expires_at: '2026-11-02T12:00:00Z' }];

  assert.deepEqual(getForecastDays({ forecast }), forecast);
  assert.deepEqual(getHourlyForecast({ hourly_forecast: hourly }), hourly);
  assert.deepEqual(getMatchingAlerts({ matching_alerts: matches }), matches);
  assert.deepEqual(getForecastDays({ forecast: null }), []);
  assert.deepEqual(getHourlyForecast({}), []);
  assert.deepEqual(getMatchingAlerts({ matching_alerts: null }), []);
});

test('prefers reverse-geocoded city, town, village, or state to display name', () => {
  assert.equal(reversePlaceName({ address: { city: 'Sample City', state: 'Sample State' } }), 'Sample City');
  assert.equal(reversePlaceName({ address: { town: 'Sample Town', state: 'Sample State' } }), 'Sample Town');
  assert.equal(reversePlaceName({ address: { village: 'Sample Village' } }), 'Sample Village');
  assert.equal(reversePlaceName({ address: { state: 'Sample State' } }), 'Sample State');
  assert.equal(reversePlaceName({ display_name: 'Sample District, Sample State' }), 'Sample District, Sample State');
  assert.equal(reversePlaceName({ address: {} }), '');
  assert.equal(reversePlaceName({ display_name: '12.3456, -78.9012' }), '');
  assert.equal(reversePlaceName({ city: 'Current location' }), '');
});

test('identifies coordinate, generic, and legacy place labels and displays safe fallbacks', () => {
  for (const label of [
    '12.3456, -78.9012',
    '-12.5 78.9',
    '12.5° N, 78.9° E',
    'My location',
    'My current area',
    'Current location',
    ' Selected Location ',
    'Saved location',
    '',
    null,
  ]) {
    assert.equal(isPlaceLabelUsable(label), false, `${String(label)} should be unresolved`);
  }

  assert.equal(isPlaceLabelUsable('Sample City'), true);
  assert.equal(displayPlaceLabel('12.3456, -78.9012'), 'Saved location');
  assert.equal(displayPlaceLabel('Current location', 'Current location'), 'Current location');
  assert.equal(displayPlaceLabel('Sample City'), 'Sample City');
});

test('validates coordinate pairs before storing or geocoding a location', () => {
  assert.equal(hasValidCoordinates('12.3', '45.6'), true);
  assert.equal(hasValidCoordinates(-90, 180), true);
  assert.equal(hasValidCoordinates('', ''), false);
  assert.equal(hasValidCoordinates(null, 45), false);
  assert.equal(hasValidCoordinates(91, 45), false);
  assert.equal(hasValidCoordinates(12, -181), false);
});

test('respects explicit CAP activity and otherwise derives activity from expiry', () => {
  const now = Date.parse('2026-11-01T10:00:00Z');
  assert.equal(alertStatus({ active: true, expires_at: '2026-11-01T09:00:00Z' }, now), 'Active');
  assert.equal(alertStatus({ active: false, expires_at: '2026-11-01T11:00:00Z' }, now), 'Inactive');
  assert.equal(alertStatus({ message_type: 'Cancel' }, now), 'Cancelled');
  assert.equal(alertStatus({ expires_at: '2026-11-01T11:00:00Z' }, now), 'Active');
  assert.equal(alertStatus({ expires_at: '2026-11-01T09:00:00Z' }, now), 'Expired');
  assert.equal(alertStatus({}, now), 'Status unavailable');
  assert.equal(alertStatus({ expires_at: 'not-a-date' }, now), 'Status unavailable');
});

test('categorizes rainfall from actual probability and precipitation amounts', () => {
  assert.equal(rainfallCategory({ precipitation_probability: 70 }), 'High rain likelihood');
  assert.equal(rainfallCategory({ precipitation_mm: 10 }), 'High rain likelihood');
  assert.equal(rainfallCategory({ precipitation_probability: 30 }), 'Moderate rain likelihood');
  assert.equal(rainfallCategory({ precipitation_mm: 2 }), 'Moderate rain likelihood');
  assert.equal(rainfallCategory({ precipitation_probability: 15, precipitation_mm: 0.4 }), 'Low rain likelihood');
  assert.equal(rainfallCategory({ precipitation_probability: 0, precipitation_mm: 0 }), 'No rain indicated');
  assert.equal(rainfallCategory({ precipitation_probability: 0 }), 'No rain indicated');
  assert.equal(rainfallCategory({}), null);
  assert.equal(rainfallCategory({ precipitation_probability: 120, precipitation_mm: -1 }), null);
});

test('accepts only HTTP(S) source links and uses the provider attribution fallback otherwise', () => {
  assert.equal(safeSourceUrl('https://example.org/feed', 'https://fallback.example/'), 'https://example.org/feed');
  assert.equal(safeSourceUrl('javascript:alert(1)', 'https://fallback.example/'), 'https://fallback.example/');
});
