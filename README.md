# MyUber

A ride-sharing backend built as three Spring Boot microservices that talk through Kafka and HTTP. Redis stores driver locations and MySQL stores rides.

> Work in progress.

## Services

| Service          | Port | Purpose                          |
|------------------|------|----------------------------------|
| location-service | 8082 | Driver locations (Redis)         |
| ride-service     | 8083 | Ride requests and status (MySQL) |
| matching-service | 8084 | Matches rides to nearby drivers  |

## Flow

1. Drivers send their location to `location-service`.
2. A rider requests a ride through `ride-service`, which publishes `ride.requested`.
3. `matching-service` finds every online driver with a fresh location within 5 km and publishes one `ride.dispatch` event.
4. `ride-service` persists the driver offers and sends them over Server-Sent Events (SSE). The first driver to accept wins through a conditional database update.
5. Offers expire after 30 seconds; if no driver accepts (or no drivers are nearby), the rider receives a no-driver status.
6. After acceptance, a six-digit start code is sent only to the rider. The assigned driver enters it to start; the rider completes the ride.

## Prerequisites

- JDK 17
- Docker Desktop

## Setup

```bash
# 1. Start Redis, MySQL, Zookeeper and Kafka
docker compose up -d

# 2. Run each service (separate terminals)
cd location-service/location-service && ./mvnw spring-boot:run
cd matching-service/matching-service && ./mvnw spring-boot:run
cd ride-service/ride-service && ./mvnw spring-boot:run
```

On Windows, use `mvnw.cmd`. Start `location-service` first.

Set `GOOGLE_CLIENT_ID` and `GOOGLE_CLIENT_SECRET` before starting `ride-service`. For local Google OAuth, register `http://localhost:5173/login/oauth2/code/google` as an authorized redirect URI. Then start the frontend:

```bash
cd frontend
npm install
npm run dev
```

Open `http://localhost:5173`. The Vite development server proxies API and OAuth requests to `ride-service` on port 8083. Browser geolocation works on localhost; production requires HTTPS.

The rider screen asks for pickup permission when **Find a ride** is clicked and takes destination latitude/longitude plus a display label. The driver screen uses SSE for incoming offers and provides accept/decline and OTP start-code controls. Run frontend checks with `npm test` and `npm run build`.

## VPS deployment

The production Compose file builds all three Spring services and the frontend, keeps MySQL/Redis/Kafka private to the Compose network, and exposes only Caddy on ports 80 and 443. Caddy serves the frontend, proxies API/OAuth/SSE requests to `ride-service`, and obtains HTTPS certificates automatically.

1. Point a domain's DNS A record to the VPS address. Allow inbound TCP ports 80 and 443 in the VPS firewall; UDP 443 enables HTTP/3.
2. On the VPS, install Docker Engine with the Compose plugin, clone this repository, and create `.env` from `.env.example`. Set the domain, ACME email, Google OAuth credentials, and strong unique database passwords; restrict the file with `chmod 600 .env`. Do not commit `.env`.
3. In Google OAuth settings, add `https://YOUR_DOMAIN/login/oauth2/code/google` as an authorized redirect URI.
4. Start the stack with `docker compose -f docker-compose.prod.yml up -d --build` and check `docker compose -f docker-compose.prod.yml ps` and `docker compose -f docker-compose.prod.yml logs`.

To validate Compose configuration before deployment, run `docker compose --env-file .env.example -f docker-compose.prod.yml config --quiet`. Replace the example values with real settings in the untracked `.env` before starting the services. The same VPS approach is intended for a single ride-service instance; SSE state is currently in memory.

## API

**location-service**

| Method | Endpoint                               | Description           |
|--------|----------------------------------------|-----------------------|
| PUT    | `/api/v1/locations/drivers/{driverId}/online` | Set driver online |
| POST   | `/api/v1/locations/drivers/{driverId}/location` | Update driver location |
| GET    | `/api/v1/locations/drivers/nearby`     | Find nearby drivers (`latitude`, `longitude`, `radius`) |
| DELETE | `/api/v1/locations/drivers/{driverId}` | Remove driver         |

Drivers should use the authenticated `ride-service` API rather than calling `location-service` directly:

| Method | Endpoint                         | Description                         |
|--------|----------------------------------|-------------------------------------|
| POST   | `/api/v1/drivers/me/online`      | Go online as the signed-in driver   |
| POST   | `/api/v1/drivers/me/location`    | Send latitude/longitude coordinates |
| DELETE | `/api/v1/drivers/me/online`      | Go offline                          |

Send location updates every five seconds while online and after location permission is granted. Redis expires location freshness after 15 seconds and the online lease after 30 seconds; only drivers with both current leases are returned by nearby searches. Update requests use the account ID from the authenticated session, not a caller-supplied driver ID.

**ride-service**

| Method | Endpoint                                  | Role   | Description |
|--------|-------------------------------------------|--------|-------------|
| POST   | `/api/v1/rides/request`                   | Rider  | Request a ride (rider ID comes from sign-in) |
| GET    | `/api/v1/rides/mine`                      | Rider  | List the signed-in rider's rides |
| GET    | `/api/v1/rides/{rideId}`                  | Either | Get a ride as its rider or assigned driver |
| GET    | `/api/v1/riders/me/rides/stream`          | Rider  | Receive ride status and start-code updates over SSE |
| GET    | `/api/v1/drivers/me/offers/stream`        | Driver | Receive ride offers over SSE |
| GET    | `/api/v1/drivers/me/offers`               | Driver | List pending offers after reconnecting |
| POST   | `/api/v1/rides/{rideId}/accept`           | Driver | Accept an offered ride; first acceptance wins |
| POST   | `/api/v1/rides/{rideId}/decline`          | Driver | Decline an offered ride |
| POST   | `/api/v1/rides/{rideId}/start`            | Driver | Start with `{"otp":"123456"}` |
| POST   | `/api/v1/rides/{rideId}/complete`         | Rider  | Complete a started ride |
| POST   | `/api/v1/rides/{rideId}/cancel`           | Rider  | Cancel before ride completion |

## Known Issues

- The rider enters destination coordinates and a label manually; no map or address geocoder is configured.
- SSE connections and notifications are in-memory; run a single `ride-service` instance for this MVP.
