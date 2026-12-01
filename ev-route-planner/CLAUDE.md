# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Project Overview

India-first EV journey intelligence engine. Given an origin, destination, vehicle, and current battery state, it produces optimized journey plans with multi-stop charging recommendations. The project uses a validation-first approach — the intelligence engine is benchmarked against existing solutions before investing in external providers or a mobile app.

Repo layout:

| Dir | What |
|---|---|
| `backend/` | Spring Boot (Maven) service — the intelligence engine and REST API |
| `frontend/` | React + Vite + Leaflet web UI (dev server on :3000, proxies `/api` → :8080) |
| `android/` | Kotlin + Jetpack Compose + OSMDroid client (Retrofit; hits `http://10.0.2.2:8080/`, the emulator's alias for host localhost) |
| `infrastructure/docker/` | `docker-compose.yml` for PostGIS |

## Commands

```bash
# Start the database (from repo root; required before running the backend)
cd infrastructure/docker && docker compose up -d
```

Backend (from `backend/`):

```bash
./mvnw clean package
./mvnw spring-boot:run
./mvnw test
./mvnw test -Dtest=MultiStopChargingPlannerTest
./mvnw test -Dtest=MultiStopChargingPlannerTest#someMethod
```

`EvRoutePlannerApplicationTests` is a `@SpringBootTest` and needs Postgres running; the other tests use Mockito and run without a DB.

Frontend (from `frontend/`): `npm install`, `npm run dev`, `npm run build`. No linter or test runner is configured.

Android: only `gradle/wrapper/gradle-wrapper.properties` is checked in (no `gradlew` script), so build via Android Studio or a local `gradle` install (e.g. `gradle assembleDebug` from `android/`).

## Infrastructure

- **Database**: PostgreSQL 17 + PostGIS (`postgis/postgis:17-3.5`), `localhost:5432`, DB/user/password all `evplanner`
- **Flyway**: migrations in `backend/src/main/resources/db/migration/`. Hibernate runs with `ddl-auto: validate`, so every entity change needs a new `V<n>__*.sql` migration. Seed vehicles/stations live in `V3__seed_test_data.sql` and `V4__more_charging_stations.sql`.
- **CORS**: `WebConfig` allows `http://localhost:*` on `/api/**`.

## Routing Providers

Selected by `evplanner.routing.provider` (env `EVPLANNER_ROUTING_PROVIDER`):

- **`fake`** (default): no network calls, used in tests and local dev
- **`google`**: calls Google Routes API (see `backend/GOOGLE_ROUTING_SETUP.md`)

```bash
export EVPLANNER_ROUTING_PROVIDER=google
export GOOGLE_MAPS_API_KEY='your-key'
```

Note: there are two `RoutingProvider` interfaces — `com.evplanner.routing.RoutingProvider` (the one the engine actually uses) and a thin one in `com.evplanner.provider`.

## Architecture

REST endpoints: `POST /api/journeys/plan` (`JourneyController` → `JourneyIntelligenceEngine`) and `GET /api/vehicles` (`VehicleController`, used by the UIs to populate the vehicle picker).

**Request flow** (`DefaultJourneyIntelligenceEngine.plan`):
1. Validate request, look up the `Vehicle`
2. `RoutingProvider.calculateRoutes` → one or more `RouteResult`s (geometry + distance + duration)
3. For each route:
   - `RouteStationFinder.findNearRoute` — PostGIS query for stations within the corridor (`evplanner.routing.station-corridor-radius-km`, default 50 km)
   - `EnergyConsumptionModel.calculate` + `ChargingStrategy.evaluate` — decides whether charging is needed
   - If so, `MultiStopChargingPlanner.plan` — bounded recursive search (max 4 stops) over eligible stations, minimizing total charging time then detour. Each stop charges to leg energy + minimum arrival SOC + a 10% buffer (`ARRIVAL_BUFFER_SOC_PERCENT`), capped at 100%. Routes with no feasible plan are dropped.
   - Destination arrival SOC is recomputed from the last stop's target SOC
   - `JourneyEvaluator.evaluate` scores the option
4. Options are sorted by `overallScore` descending; the first becomes the recommended option in `JourneyPlan`

**Scoring** (`JourneyEvaluator`, weights in `JourneyScore`): four 0–100 dimensions combined as
time efficiency 0.40 + arrival buffer 0.25 + charging experience 0.20 + safety 0.15.
- Time: 60% drive/(drive+charging) ratio + 40% absolute duration vs. 480-min reference
- Buffer: arrival SOC above the requested minimum, normalized to the usable range
- Experience: 60% stop count (vs. max 4) + 40% average charger kW (vs. 150 kW reference)
- Safety: lowest SOC at any stop or destination, floored at 5%

`MAX_STOPS = 4` is duplicated in `MultiStopChargingPlanner` and `JourneyEvaluator`; keep them in sync.

`DefaultJourneyIntelligenceEngine` has extra backward-compatible constructors used by tests; the `@Autowired` one is the production path.

**Package responsibilities** (`backend/src/main/java/com/evplanner/`):

| Package | Role |
|---|---|
| `api` | REST controllers, exception handler, CORS config |
| `intelligence` | Orchestration engine, `JourneyEvaluator`/`JourneyScore` scoring |
| `charging` | Multi-stop planner, eligibility, reachability, charging strategy |
| `routing` | `RoutingProvider`, fake and Google implementations, route geometry / station-position utilities |
| `energy` | SOC arithmetic given vehicle, distance, and reserve |
| `station` | `ChargingStation`/`ChargingConnector` JPA entities, repositories, `RouteStationFinder` |
| `vehicle` | `Vehicle` JPA entity and repository |
| `journey` | Immutable domain records: `JourneyRequest`, `JourneyPlan`, `JourneyOption`, `ChargingStopPlan` |

## Gotchas

- Station detour (straight-line distance from route to station) is added to leg energy in both directions in `MultiStopChargingPlanner`, and the planner's `destinationArrivalSocPercent` is the source of truth for arrival SOC — don't recompute it from along-route distance.
- Charging power must come from `ChargingStationEligibilityService.maxCompatiblePowerKw` (vehicle's connector type only), and station `status` is filtered by `isOperational`.
- When the API response shape changes, update all three consumers: `frontend/src/api/journeyApi.js` + components, and `android/.../api/ApiModels.kt`.
