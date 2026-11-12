ALTER TABLE users ADD COLUMN IF NOT EXISTS location_name VARCHAR(255);
ALTER TABLE incidents ADD COLUMN IF NOT EXISTS location_name VARCHAR(255);
ALTER TABLE alert_region_subscriptions ADD COLUMN IF NOT EXISTS location_name VARCHAR(255);
ALTER TABLE shelters ADD COLUMN IF NOT EXISTS location_name VARCHAR(255);
ALTER TABLE road_hazards ADD COLUMN IF NOT EXISTS location_name VARCHAR(255);
ALTER TABLE resq_feature_records ADD COLUMN IF NOT EXISTS location_name VARCHAR(255);
ALTER TABLE disaster_events ADD COLUMN IF NOT EXISTS location_name VARCHAR(255);
ALTER TABLE external_records ADD COLUMN IF NOT EXISTS location_name VARCHAR(255);
ALTER TABLE power_daily ADD COLUMN IF NOT EXISTS location_name VARCHAR(255);

UPDATE incidents
SET location_name = NULLIF(BTRIM(area), '')
WHERE location_name IS NULL;

UPDATE alert_region_subscriptions
SET location_name = NULLIF(BTRIM(region_label), '')
WHERE location_name IS NULL;
