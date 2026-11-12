# ResQ realtime code bundle

These are complete file replacements for the first realtime feature: incident, NGO task, and alert screens refresh when relevant server-side changes happen.

## Replace existing files

Copy each file in this bundle over the file at the same path in your project:

- `src/App.jsx`
- `src/api.js`
- `src/useLoad.js`
- `src/main/java/com/resq/IncidentController.java`
- `src/main/java/com/resq/OpsController.java`

## Add new files

Copy these into the matching paths:

- `src/live.js`
- `src/main/java/com/resq/LiveUpdateController.java`
- `src/main/java/com/resq/LiveUpdateService.java`

No Maven or npm dependencies are required with the supplied Spring Boot Web and Vite/React setup. Start the backend with `mvn spring-boot:run` and frontend with `npm run dev`.

The event stream contains refresh notifications only. The browser then fetches data through the existing authenticated API. This bundle is prepared from the source archive and the `pom.xml`/`package.json` text supplied in chat; it has not been built against your full checkout.
