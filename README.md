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
3. `matching-service` finds nearby drivers and publishes `ride.matched`.
4. `ride-service` updates the ride.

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

## API

**location-service**

| Method | Endpoint                               | Description           |
|--------|----------------------------------------|-----------------------|
| POST   | `/api/v1/locations/drivers/update`     | Update driver location |
| GET    | `/api/v1/locations/drivers/nearby`     | Find nearby drivers (`latitude`, `longitude`, `radius`) |
| DELETE | `/api/v1/locations/drivers/{driverId}` | Remove driver         |

**ride-service**

| Method | Endpoint                           | Description          |
|--------|------------------------------------|----------------------|
| POST   | `/api/v1/rides/request`            | Request a ride       |
| GET    | `/api/v1/rides/{rideId}`           | Get a ride           |
| GET    | `/api/v1/rides/rider/{riderId}`    | List a rider's rides |
| GET    | `/api/v1/rides/{rideId}/start`     | Start ride           |
| GET    | `/api/v1/rides/{rideId}/complete`  | Complete ride        |
| GET    | `/api/v1/rides/{rideId}/cancel`    | Cancel ride          |

## Known Issues

- Spring Boot versions differ between services (4.0.0 vs 4.1.2).
- Ride actions use `GET` instead of `PUT`/`PATCH`.
- Database credentials are hardcoded for local development.
