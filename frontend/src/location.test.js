import assert from 'node:assert/strict';
import { afterEach, beforeEach, test } from 'node:test';
import { getCurrentLocation, getSavedCurrentLocation, setSavedCurrentLocation } from './location.js';

const originalLocalStorage = Object.getOwnPropertyDescriptor(globalThis, 'localStorage');
const originalNavigator = Object.getOwnPropertyDescriptor(globalThis, 'navigator');

beforeEach(() => {
  const values = new Map();
  Object.defineProperty(globalThis, 'localStorage', {
    configurable: true,
    value: {
      getItem: (key) => values.get(key) || null,
      setItem: (key, value) => values.set(key, value),
      removeItem: (key) => values.delete(key),
    },
  });
});

afterEach(() => {
  if (originalLocalStorage) Object.defineProperty(globalThis, 'localStorage', originalLocalStorage);
  else delete globalThis.localStorage;
  if (originalNavigator) Object.defineProperty(globalThis, 'navigator', originalNavigator);
  else delete globalThis.navigator;
});

test('reuses the explicitly selected location without asking the browser again', async () => {
  let requests = 0;
  Object.defineProperty(globalThis, 'navigator', {
    configurable: true,
    value: {
      geolocation: {
        getCurrentPosition(success) {
          requests += 1;
          success({ coords: { latitude: 12.34, longitude: 56.78 } });
        },
      },
    },
  });

  assert.deepEqual(await getCurrentLocation(), { lat: 12.34, lon: 56.78 });
  assert.deepEqual(await getCurrentLocation(), { lat: 12.34, lon: 56.78 });
  assert.equal(requests, 1);
});

test('saves an edited location and its place name for dashboard reuse', () => {
  setSavedCurrentLocation({ lat: 12.34, lon: 56.78, city: 'Sample City' });
  assert.deepEqual(getSavedCurrentLocation(), { lat: 12.34, lon: 56.78, city: 'Sample City' });
});

test('rejects invalid coordinates instead of saving them as the current location', () => {
  assert.throws(() => setSavedCurrentLocation({ lat: 91, lon: 0 }), /valid location/);
  assert.equal(getSavedCurrentLocation(), null);
});
