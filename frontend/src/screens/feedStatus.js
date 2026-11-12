export function providerSyncState(status) {
  if (status?.last_error) return 'error';
  if (status?.last_success_at) return 'healthy';
  return 'unknown';
}

export function feedSyncState(statuses, sources) {
  const states = sources.map((source) => providerSyncState(statuses?.[source]));
  if (states.includes('error')) return 'error';
  if (states.length > 0 && states.every((state) => state === 'healthy')) return 'healthy';
  return 'unknown';
}

export function formatFeedRefreshResult(result) {
  const providers = [
    ['GDACS', result?.gdacs_updated, 'processed'],
    ['EONET', result?.eonet_updated, 'new'],
  ];
  const summaries = providers.flatMap(([source, count, label]) => {
    if (Number.isFinite(count)) return [`${source}: ${count} ${label}`];
    if (typeof count === 'string' && count.startsWith('failed:')) return [`${source}: sync failed`];
    return [];
  });
  return summaries.length
    ? `Feed refresh completed · ${summaries.join(' · ')}`
    : 'Feed refresh completed';
}
