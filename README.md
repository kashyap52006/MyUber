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

- Browser screens for rider requests and driver offer actions are not implemented yet.
- SSE connections and notifications are in-memory; run a single `ride-service` instance for this MVP.
- Database credentials are hardcoded for local development.
