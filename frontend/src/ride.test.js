import assert from "node:assert/strict";
import test from "node:test";
import { buildRideRequest, parseEventData, rideIsActive } from "./ride.js";

test("builds the API request from browser pickup and entered destination", () => {
  assert.deepEqual(
    buildRideRequest(
      { latitude: "37.5", longitude: "-122.2" },
      { latitude: "37.6", longitude: "-122.3", address: "Central Station" },
    ),
    {
      pickupLatitude: 37.5,
      pickupLongitude: -122.2,
      pickupAddress: "Current location",
      dropLatitude: 37.6,
      dropLongitude: -122.3,
      dropAddress: "Central Station",
    },
  );
});

test("rejects out-of-range destination coordinates", () => {
  assert.throws(
    () => buildRideRequest(
      { latitude: 0, longitude: 0 },
      { latitude: 91, longitude: 0, address: "Somewhere" },
    ),
    /Destination latitude/,
  );
});

test("rejects empty coordinates instead of silently turning them into zero", () => {
  assert.throws(
    () => buildRideRequest(
      { latitude: "", longitude: 0 },
      { latitude: 1, longitude: 1, address: "Somewhere" },
    ),
    /Pickup latitude/,
  );
});

test("requires a destination label", () => {
  assert.throws(
    () => buildRideRequest(
      { latitude: 0, longitude: 0 },
      { latitude: 1, longitude: 1, address: "  " },
    ),
    /destination name or address/,
  );
});

test("parses JSON SSE events and preserves plain string event data", () => {
  assert.deepEqual(parseEventData('{"rideId":"ride-1"}'), { rideId: "ride-1" });
  assert.equal(parseEventData('"ride-1"'), "ride-1");
  assert.equal(parseEventData("ride-1"), "ride-1");
});

test("identifies which ride statuses prevent requesting a second ride", () => {
  assert.equal(rideIsActive("MATCHING"), true);
  assert.equal(rideIsActive("RIDE_STARTED"), true);
  assert.equal(rideIsActive("NO_DRIVER_AVAILABLE"), false);
  assert.equal(rideIsActive("COMPLETED"), false);
});
