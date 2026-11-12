# ResQ Network – React frontend + Spring Boot API + Python AI service

```
Browser (React/Vite, :5173) --JSON--> Spring Boot API (:8081) --JSON--> Python AI service (:5000)
                                               |
                                               +--> PostgreSQL
```
* `frontend/` React + Vite web app; Vite proxies `/api` requests to Spring Boot.
* `backend/` Java 25 + Spring Boot 3 REST API, PostgreSQL persistence, authentication, and NGO allocation.
* `ml-service/` Python AI API for severity, resource-need prediction, allocation, and simulation.
* Weather uses Open-Meteo's free forecast and geocoding APIs; no weather API key is required.
* `frontend/android/` Capacitor Android app; installable debug APK builds are available for Android phones and emulators.

## Quick start
After installing the tools below and creating the PostgreSQL database:
1. Set `DB_USERNAME` and `DB_PASSWORD` in the backend process environment using your PostgreSQL account details (see `backend/.env.example`). These values are blank by default; Spring Boot does not load `.env` files automatically.
2. Run `setup-ai.bat` once on Windows (`./setup-ai.sh` on Mac/Linux).
3. Start the AI service, backend, and frontend in three separate terminals:
   - Windows: `run-ai.bat`, `run-backend.bat`, and `run-frontend.bat`.
   - Mac/Linux: `./run-ai.sh`, `./run-backend.sh`, then from `frontend/` run `npm install` and `npm run dev`.
4. Open **http://localhost:5173**. The React frontend is configured to use the live backend at port 8081.
   Backend health (including AI status): http://localhost:8081/api/health

## 1. Install the tools (one time)
| Tool | Why | How |
|---|---|---|
| **JDK 25 or newer** | run Java | https://adoptium.net (Temurin). Check: `java -version` |
| **Maven 3.9+** | build/run Spring Boot | https://maven.apache.org/download.cgi (unzip, add its `bin` folder to PATH). Check: `mvn -version` |
| **Python 3.10+** | AI service | https://www.python.org/downloads/ (Windows: tick "Add Python to PATH"). Check: `python --version` |
| **PostgreSQL 16+** | database | https://www.postgresql.org/download/ (includes pgAdmin). Remember the `postgres` password. |
| **Android Studio** | Android SDK and native app builds | https://developer.android.com/studio (install Android SDK Platform 36 and Build-Tools 36). |
| **VS Code** (or IntelliJ) | edit code | VS Code + "Extension Pack for Java" + "Spring Boot Extension Pack" + "Python" |

## 1b. Create the database (once)
Create the PostgreSQL database configured by `spring.datasource.url` in
`backend/src/main/resources/application.properties`. Set `DB_USERNAME` and `DB_PASSWORD` in the backend process environment to connect.

## 2. Set up and start the Python AI service (Terminal 1)
```
cd ml-service
python -m venv venv
venv\Scripts\activate               # Mac/Linux: source venv/bin/activate
pip install -r requirements.txt
python generate_data.py             # random training data (6000 incidents)
python train.py                     # trains + saves both models, prints accuracy
python server.py                    # leave running: http://localhost:5000
```
Test: open http://localhost:5000/health  ->  {"status": "ok"}

## 3. Start the Spring Boot backend (Terminal 2)
```
cd backend
mvn spring-boot:run
```
First run downloads libraries (a few minutes, internet needed). The API listens on port 8081.
On first start with an empty database, it creates tables. Demo accounts and related sample records are seeded only when `RESQ_DEMO_PASSWORD` is set to a non-empty value; otherwise account/demo seeding is skipped. Existing database users are never changed. Set this variable in the backend process environment if you want demo accounts (the same configured password is used for each seeded account).

### Store readable location names
The backend now stores an optional `location_name` alongside latitude/longitude for users, incidents, alert-region subscriptions, shelters, road hazards, feature records, disaster events, external records, and NASA POWER daily rows. Coordinates are retained for maps, distance calculations, weather, and routing. The additive migration backfills only existing incident-area and alert-region labels; ambiguous fields such as event categories or hospital names are not treated as geographic names, and coordinate-only records remain `NULL` rather than receiving guessed names.

Back up the database before applying this migration. From the project root, create a backup (PostgreSQL will prompt for the database password):
```powershell
pg_dump --host localhost --port 5432 --username postgre --format custom --file resq-before-location-names.dump resque
```
Then apply the migration with errors stopping immediately:
```powershell
psql --host localhost --port 5432 --username postgre --dbname resque --set ON_ERROR_STOP=on --file backend/src/main/resources/db/migration/V1__add_location_names.sql
```
Use the database username/database name configured for your own PostgreSQL setup if they differ. Hibernate's `ddl-auto=update` can add entity columns at startup, but this explicit SQL migration is required for the safe text-label backfill. It does not drop tables, delete rows, or replace coordinates.

### Account sign-in
Citizens, NGOs, and admins sign in with their email address and password. Registration
does not require email verification or SMTP configuration.

### NASA FIRMS fire hotspots
Set `NASA_API_KEY` in the backend process environment to enable NASA FIRMS fire-hotspot data. An unset or blank value leaves FIRMS unavailable and the service reports it as waiting; the other NASA feeds continue to operate. `backend/.env.example` lists the variable (copy it to your environment configuration and fill it in; Spring Boot does not load `.env` files automatically).

## 4. Start the React frontend (Terminal 3)
```
cd frontend
npm install
npm run dev
```
Vite listens on port 5173 and proxies `/api` requests to `http://localhost:8081`.

## 5. Build and install the Android app
The Android project is already configured with Capacitor. Install Android Studio and its Android SDK, start the Spring Boot backend, then open a terminal in `frontend/`.

Choose the backend address for the device in `frontend/.env.local` (this file is ignored by git):
```dotenv
VITE_DEMO_MODE=false
VITE_API_BASE=http://10.0.2.2:8081
```
`10.0.2.2` reaches the host computer from the Android emulator. For a physical phone on the same Wi-Fi, use the computer's LAN IPv4 address instead, for example `http://192.168.1.20:8081`; allow inbound port 8081 through the computer firewall. Do not use `localhost` for a physical phone, because it would refer to the phone itself. Keep `VITE_API_BASE` empty to use the emulator default.

Build the installable debug APK:
```powershell
npm run android:apk
```
The APK is written to `frontend/android/app/build/outputs/apk/debug/app-debug.apk`. Transfer it to the Android device and install it; Android may ask you to allow installs from the app used to open the APK. The configured API address is baked into the app, so rebuild after changing it.

HTTP backend access is enabled only for the Android **debug** build. For a distributable release, configure `VITE_API_BASE` with the deployed backend's HTTPS URL, run `npm run build:app`, then use `npm run android:open` and Android Studio's **Build > Generate Signed Bundle / APK** to create a signed release. Keep the release backend on HTTPS and do not distribute the debug APK or embed credentials in the frontend.

The app bundles the frontend, but live accounts, reports, weather, and other backend-powered features still require the Spring Boot/PostgreSQL services to be reachable. This repository currently contains an Android platform project; building an iOS app requires adding the iOS Capacitor platform on macOS.

### Mobile notifications and vibration
While signed in, tap the bell control in the app header and allow notifications. The app vibrates and shows a notification for newly received official alerts for subscribed regions and newly assigned NGO tasks. Task assignment checks run while the app is open; official alert checks refresh periodically. These are app notifications, not background push or emergency cell broadcasts, and do not replace official warning channels.

| Role  | Email          |
|-------|----------------|
| Admin | admin@resq.com |
| NGO   | ngo@resq.com   |
| User  | user@resq.com  |

Look at the tables in pgAdmin: resq > Schemas > public > Tables.
Tables: users, tokens, incidents, resources, tasks, alerts, historical_events (made from the classes `User`, `Incident`, ... by Hibernate).

## 5. Try the full flow
1. **User**: On Home, open Report Emergency -> optionally take a photo, record a video, or choose existing media from the device (JPEG/PNG/WebP photos up to 5 MB; MP4/WebM/MOV/3GPP videos up to 25 MB) -> Java calls Python -> you get severity + predicted needs.
2. **Admin**: Dashboard -> "AI Allocate" -> nearest NGOs with stock get tasks.
3. **NGO**: Tasks -> Accept -> Show route to view the hazard-aware driving route from the NGO base to the incident -> Start navigation for Google Maps turn-by-turn directions -> Start – En route -> Mark completed; Inventory changes. Route and navigation actions are shown on accepted/in-progress task cards. Use "Disaster test cases" on the NGO home or tasks page to practice the same flow with local-only flood, cyclone, landslide, and fire scenarios; accepted/active and completed samples also appear in their corresponding incident lists. In frontend preview mode their map path is simulated, while backend-connected mode requests a road route. Sample status changes never change live reports or inventory.
   NGO users can open More/Profile -> Edit NGO profile to update the contact name, organization name, phone, and base coordinates; the base can be filled from browser location access.
4. Everyone: Insights opens the historical incidents page, which lists past disaster records; selecting one opens an impact article with casualties, area, economic loss, and data limitations. Early-reporting savings are not estimated because verified reporting-time and response-outcome data are not stored.
5. The dedicated **Weather & Alerts** page provides current Open-Meteo conditions, the next 24 hours, and a seven-day forecast for the active location. Users and NGOs can search and save multiple places, refresh weather and nearby NDMA Sachet CAP alerts, and view stale/source-unavailable status without substituting demo weather. Rainfall categories summarize forecast probability/amount and are informational, not official warnings; official CAP alerts are displayed separately from forecast guidance.
6. On the map, NGOs can route from their own base to reported incidents. When public users allow location access, ResQ finds the nearest open shelter within 50 km and displays walking or vehicle directions; users can also choose another open shelter. User and NGO dashboards detect the current device location when no location has been saved. Use **Edit** on the dashboard location card to refresh device location or search for a different city/address; the chosen coordinates and place name are saved locally and reused by dashboard weather, reporting, alerts, maps, and profile forms. "Start navigation" opens Google Maps with the selected origin, destination, and travel mode for turn-by-turn directions.
   Each trip offers a fastest route and a Dijkstra-selected route that penalizes reported road hazards. ResQ's routes are advisory routes from OpenStreetMap alternatives, not real-time safety guarantees, and Google Maps navigation may choose a different route. Seeded shelter records are demo placeholders and must be replaced with locally verified shelter data.
7. Public users can choose their current location on the home screen to check the official NDMA Sachet RSS/CAP feed. The home screen displays Sachet alerts only when they match the selected location. ResQ matches CAP circles/boundaries when available and otherwise can use an approximate city-name match; exact coverage must be confirmed in the linked official alert. The selected coordinates stay in this browser and are sent to ResQ for nearby matching; they may also be sent to OpenStreetMap for city lookup if boundary data is unavailable. Results refresh every five minutes while the home screen is open; app notifications do not replace Sachet app, cell-broadcast, or other official emergency notifications.

## What each Java file does (backend/src/main/java/com/resq)
| File | Job |
|---|---|
| `ResqApplication` | starts the app |
| `User, Token, Incident, Resource, Task, Alert, HistoricalEvent` | **entities = database tables** |
| `*Repo` | ready-made database queries (Spring writes the code) |
| `Requests` | shape + validation of incoming JSON |
| `Auth` | password hashing, login tokens, role checks |
| `MlClient` | calls the Python service |
| `Allocator` | resource allocation (nearest NGO first, uses stock) |
| `AuthController, IncidentController, OpsController, SachetAlertController` | the API endpoints (`/api/...`) |
| `SachetAlertService` | imports the NDMA Sachet RSS/CAP feed and matches active alert coverage to a user-provided location |
| `Dto` | converts DB objects to JSON for the frontend |
| `ApiExceptionHandler` | errors as `{"detail": "..."}` |
| `DataSeeder` | demo data on first start |

## Common problems
* "AI service is not running" -> start `python server.py` on port 5000 first and check `/api/health`.
* Demo incidents missing -> the AI service must be running before a fresh backend database is seeded.
* Incident prediction errors -> Java sends the seven model fields (`type`, `people_affected`, `urgency`, `hazard_intensity`, `pop_density`, `road_blocked`, `hours_since_start`) to Python. Incident type must be `flood`, `cyclone`, `landslide`, `earthquake`, or `fire`; urgency maps Low/Medium/High to 1/2/3 and blocked roads to 0/1. Because reports do not collect population density or hazard-onset time, the current domain defaults are 5,000 people/km² (the incident entity default) and 0 hours for a newly submitted report. Invalid values are rejected by the backend before the AI request.
* Port 8081 busy -> change `server.port` in `backend/src/main/resources/application.properties` and update `VITE_API_TARGET` in `frontend/.env`.
* Changed an entity (table)? Hibernate updates tables automatically; for a clean start reset the schema (see above).
* `password authentication failed` -> fix the PostgreSQL credentials. `database does not exist` -> create the database specified in the datasource URL.
* `mvn` not found -> Maven's `bin` folder is not on PATH; reopen the terminal after adding it.

## Next steps
Real data (replace `training_data.csv`, same columns, retrain via Admin > More > Retrain) · Spring Security + JWT · maps (Leaflet) · deploy
(Docker / Render / AWS).