export function buildRideRequest(pickup, destination) {
  const toCoordinate = (value) => (
    typeof value === "string" && value.trim() === "" ? Number.NaN : Number(value)
  );
  const pickupLatitude = toCoordinate(pickup.latitude);
  const pickupLongitude = toCoordinate(pickup.longitude);
  const dropLatitude = toCoordinate(destination.latitude);
  const dropLongitude = toCoordinate(destination.longitude);
  const dropAddress = String(destination.address || "").trim();

  if (!Number.isFinite(pickupLatitude) || pickupLatitude < -90 || pickupLatitude > 90) {
    throw new Error("Pickup latitude must be between -90 and 90.");
  }
  if (!Number.isFinite(pickupLongitude) || pickupLongitude < -180 || pickupLongitude > 180) {
    throw new Error("Pickup longitude must be between -180 and 180.");
  }
  if (!Number.isFinite(dropLatitude) || dropLatitude < -90 || dropLatitude > 90) {
    throw new Error("Destination latitude must be between -90 and 90.");
  }
  if (!Number.isFinite(dropLongitude) || dropLongitude < -180 || dropLongitude > 180) {
    throw new Error("Destination longitude must be between -180 and 180.");
  }
  if (!dropAddress) {
    throw new Error("Enter a destination name or address.");
  }

  return {
    pickupLatitude,
    pickupLongitude,
    pickupAddress: "Current location",
    dropLatitude,
    dropLongitude,
    dropAddress,
  };
}

export function parseEventData(data) {
  try {
    return JSON.parse(data);
  } catch {
    return data;
  }
}

export function rideIsActive(status) {
  return ["REQUESTED", "MATCHING", "ACCEPTED", "DRIVER_ARRIVING", "RIDE_STARTED"].includes(status);
}
