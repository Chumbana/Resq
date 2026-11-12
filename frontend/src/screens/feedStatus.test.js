import assert from 'node:assert/strict';
import { test } from 'node:test';
import { feedSyncState, formatFeedRefreshResult, providerSyncState } from './feedStatus.js';

test('provider status is healthy only after a successful sync without a current error', () => {
  assert.equal(providerSyncState({ last_success_at: '2026-11-08T10:00:00Z' }), 'healthy');
  assert.equal(providerSyncState({
    last_success_at: '2026-11-08T10:00:00Z',
    last_error: 'Provider sync failed',
  }), 'error');
});

test('missing success and error are unknown, including a recorded but unsuccessful attempt', () => {
  assert.equal(providerSyncState(undefined), 'unknown');
  assert.equal(providerSyncState({}), 'unknown');
  assert.equal(providerSyncState({ last_attempt_at: '2026-11-08T10:00:00Z' }), 'unknown');
});

test('feed status is healthy only when every source is healthy and surfaces any provider error', () => {
  const allHealthy = {
    GDACS: { last_success_at: '2026-11-08T10:00:00Z' },
    EONET: { last_success_at: '2026-11-08T10:00:00Z' },
  };
  assert.equal(feedSyncState(allHealthy, ['GDACS', 'EONET']), 'healthy');
  assert.equal(feedSyncState({ GDACS: allHealthy.GDACS }, ['GDACS', 'EONET']), 'unknown');
  assert.equal(feedSyncState({
    ...allHealthy,
    EONET: { last_error: 'Provider unavailable' },
  }, ['GDACS', 'EONET']), 'error');
});

test('refresh summary reports individual provider results and failures', () => {
  assert.equal(
    formatFeedRefreshResult({ gdacs_updated: 82, eonet_updated: 38 }),
    'Feed refresh completed · GDACS: 82 processed · EONET: 38 new',
  );
  assert.equal(
    formatFeedRefreshResult({ gdacs_updated: 'failed: provider unavailable', eonet_updated: 4 }),
    'Feed refresh completed · GDACS: sync failed · EONET: 4 new',
  );
  assert.equal(formatFeedRefreshResult({ firms_updated: 0 }), 'Feed refresh completed');
});
