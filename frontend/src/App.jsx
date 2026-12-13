import { useCallback, useEffect, useRef, useState } from "react";
import { buildRideRequest, parseEventData, rideIsActive } from "./ride.js";

async function getCurrentUser() {
  const response = await fetch("/api/v1/auth/me", { credentials: "same-origin" });
  if (response.status === 401) return null;
  if (!response.ok) throw new Error("Could not load your account.");
  return response.json();
}

async function apiRequest(url, method = "GET", body) {
  const headers = {};
  if (body !== undefined) headers["Content-Type"] = "application/json";

  if (method !== "GET") {
    const csrfResponse = await fetch("/api/v1/auth/csrf", {
      credentials: "same-origin",
    });
    if (!csrfResponse.ok) throw new Error("Could not prepare a secure request.");
    const csrf = await csrfResponse.json();
    headers[csrf.headerName] = csrf.token;
  }

  const response = await fetch(url, {
    method,
    credentials: "same-origin",
    headers,
    body: body === undefined ? undefined : JSON.stringify(body),
  });
  if (!response.ok) {
    let message = `Request failed (${response.status}).`;
    try {
      const bodyText = await response.text();
      try {
        const payload = JSON.parse(bodyText);
        message = payload.error || message;
      } catch {
        if (bodyText) message = bodyText;
      }
    } catch {
      // Keep the HTTP status message when the response body cannot be read.
    }
    throw new Error(message);
  }
  return response.status === 204 ? null : response.json();
}

function readBrowserLocation() {
  return new Promise((resolve, reject) => {
    if (!navigator.geolocation) {
      reject(new Error("This browser does not support location access."));
      return;
    }
    navigator.geolocation.getCurrentPosition(
      ({ coords }) => resolve({ latitude: coords.latitude, longitude: coords.longitude }),
      (error) => {
        const message = error.code === error.PERMISSION_DENIED
          ? "Location permission is required for this action."
          : "Could not read your location. Please try again.";
        reject(new Error(message));
      },
      { enableHighAccuracy: true, maximumAge: 0, timeout: 15000 },
    );
  });
}

function upsertById(items, item, idKey) {
  return [item, ...items.filter((current) => current[idKey] !== item[idKey])];
}

function RideSummary({ ride }) {
  return (
    <div className="ride-summary">
      <div className="status-row">
        <span className={`status-dot ${rideIsActive(ride.status) ? "active" : ""}`} />
        <strong>{ride.status.replaceAll("_", " ")}</strong>
      </div>
      <p><span>Pickup</span>{ride.pickupAddress}</p>
      <p><span>Destination</span>{ride.dropAddress}</p>
      <p className="fare">Estimated fare: Rs. {Number(ride.estimatedFare).toFixed(2)}</p>
    </div>
  );
}

export default function App() {
  const [user, setUser] = useState(undefined);
  const [busy, setBusy] = useState(false);
  const [online, setOnline] = useState(false);
  const [status, setStatus] = useState("Checking sign-in...");
  const [error, setError] = useState("");

  const [offers, setOffers] = useState([]);
  const [driverRide, setDriverRide] = useState(null);
  const [startCode, setStartCode] = useState("");

  const [rides, setRides] = useState([]);
  const [selectedRide, setSelectedRide] = useState(null);
  const [riderStartCode, setRiderStartCode] = useState(null);
  const [riderStreamReady, setRiderStreamReady] = useState(false);
  const [dropLatitude, setDropLatitude] = useState("");
  const [dropLongitude, setDropLongitude] = useState("");
  const [dropAddress, setDropAddress] = useState("");

  const timer = useRef(null);
  const updateInProgress = useRef(false);
  const driverRideRef = useRef(null);

  useEffect(() => {
    driverRideRef.current = driverRide;
  }, [driverRide]);

  const stopUpdates = useCallback(() => {
    if (timer.current !== null) {
      window.clearInterval(timer.current);
      timer.current = null;
    }
    updateInProgress.current = false;
  }, []);

  const refreshRides = useCallback(async () => {
    const currentRides = await apiRequest("/api/v1/rides/mine");
    setRides(currentRides);
    setSelectedRide((current) => {
      if (current) {
        const refreshed = currentRides.find((ride) => ride.id === current.id);
        if (refreshed) return refreshed;
      }
      return currentRides.find((ride) => rideIsActive(ride.status)) || currentRides[0] || null;
    });
  }, []);

  const refreshOffers = useCallback(async () => {
    const pending = await apiRequest("/api/v1/drivers/me/offers");
    setOffers(pending);
  }, []);

  useEffect(() => {
    let active = true;
    getCurrentUser()
      .then((currentUser) => {
        if (!active) return;
        setUser(currentUser);
        setStatus(currentUser ? "Signed in" : "Sign in to continue.");
      })
      .catch((requestError) => {
        if (!active) return;
        setError(requestError.message);
        setStatus("Could not connect to MyUber.");
      });

    return () => {
      active = false;
      stopUpdates();
    };
  }, [stopUpdates]);

  useEffect(() => {
    if (user?.role !== "RIDER") {
      setRiderStreamReady(false);
      return undefined;
    }

    let active = true;
    setRiderStreamReady(false);
    refreshRides().catch((requestError) => {
      if (active) setError(requestError.message);
    });
    const stream = new EventSource("/api/v1/riders/me/rides/stream");
    stream.onopen = () => {
      if (active) setRiderStreamReady(true);
    };
    stream.onerror = () => {
      if (active) setRiderStreamReady(false);
    };
    stream.addEventListener("ride-update", (event) => {
      if (!active) return;
      const notification = parseEventData(event.data);
      if (notification?.ride) {
        setSelectedRide(notification.ride);
        setRides((current) => upsertById(current, notification.ride, "id"));
        setRiderStartCode(notification.startOtp || null);
      }
    });

    return () => {
      active = false;
      stream.close();
    };
  }, [user?.role, refreshRides]);

  useEffect(() => {
    if (user?.role !== "DRIVER" || !online) return undefined;

    let active = true;
    refreshOffers().catch((requestError) => {
      if (active) setError(requestError.message);
    });
    const stream = new EventSource("/api/v1/drivers/me/offers/stream");
    stream.onopen = () => {
      if (active) refreshOffers().catch((requestError) => setError(requestError.message));
    };
    stream.addEventListener("ride-offer", (event) => {
      if (!active) return;
      const offer = parseEventData(event.data);
      if (offer?.rideId) setOffers((current) => upsertById(current, offer, "rideId"));
    });
    stream.addEventListener("offer-closed", (event) => {
      if (!active) return;
      const rideId = parseEventData(event.data);
      setOffers((current) => current.filter((offer) => offer.rideId !== rideId));
      if (driverRideRef.current?.id === rideId) {
        apiRequest(`/api/v1/rides/${rideId}`)
          .then(setDriverRide)
          .catch((requestError) => setError(requestError.message));
      }
    });

    return () => {
      active = false;
      stream.close();
    };
  }, [user?.role, online, refreshOffers]);

  async function chooseRole(role) {
    setBusy(true);
    setError("");
    try {
      const updatedUser = await apiRequest("/api/v1/auth/role", "PUT", { role });
      setUser(updatedUser);
      setStatus("Role saved.");
    } catch (requestError) {
      setError(requestError.message);
    } finally {
      setBusy(false);
    }
  }

  async function sendLocation() {
    if (updateInProgress.current) return;
    updateInProgress.current = true;
    try {
      const location = await readBrowserLocation();
      await apiRequest("/api/v1/drivers/me/location", "POST", location);
      setStatus("Online - location updated.");
      setError("");
    } catch (requestError) {
      setError(requestError.message);
    } finally {
      updateInProgress.current = false;
    }
  }

  async function goOnline() {
    setBusy(true);
    setError("");
    try {
      const firstLocation = await readBrowserLocation();
      await apiRequest("/api/v1/drivers/me/online", "POST");
      try {
        await apiRequest("/api/v1/drivers/me/location", "POST", firstLocation);
      } catch (requestError) {
        await apiRequest("/api/v1/drivers/me/online", "DELETE");
        throw requestError;
      }
      setOnline(true);
      setStatus("Online - location updates every five seconds.");
      timer.current = window.setInterval(sendLocation, 5000);
    } catch (requestError) {
      setError(requestError.message);
      setStatus("Not online.");
    } finally {
      setBusy(false);
    }
  }

  async function goOffline() {
    setBusy(true);
    setError("");
    stopUpdates();
    try {
      await apiRequest("/api/v1/drivers/me/online", "DELETE");
      setOnline(false);
      setOffers([]);
      setStatus("You are offline.");
    } catch (requestError) {
      setError(requestError.message);
      setStatus("Could not confirm offline status.");
    } finally {
      setBusy(false);
    }
  }

  async function acceptOffer(offer) {
    setBusy(true);
    setError("");
    try {
      const accepted = await apiRequest(`/api/v1/rides/${offer.rideId}/accept`, "POST");
      setDriverRide(accepted);
      setOffers((current) => current.filter((item) => item.rideId !== offer.rideId));
      setStatus("Ride accepted. Ask the rider for their start code.");
    } catch (requestError) {
      setError(requestError.message);
      refreshOffers().catch(() => {});
    } finally {
      setBusy(false);
    }
  }

  async function declineOffer(offer) {
    setBusy(true);
    setError("");
    try {
      await apiRequest(`/api/v1/rides/${offer.rideId}/decline`, "POST");
      setOffers((current) => current.filter((item) => item.rideId !== offer.rideId));
    } catch (requestError) {
      setError(requestError.message);
    } finally {
      setBusy(false);
    }
  }

  async function startAcceptedRide(event) {
    event.preventDefault();
    if (!driverRide) return;
    setBusy(true);
    setError("");
    try {
      const started = await apiRequest(
        `/api/v1/rides/${driverRide.id}/start`,
        "POST",
        { otp: startCode },
      );
      setDriverRide(started);
      setStartCode("");
      setStatus("Ride started.");
    } catch (requestError) {
      setError(requestError.message);
    } finally {
      setBusy(false);
    }
  }

  async function requestRide(event) {
    event.preventDefault();
    if (!riderStreamReady) {
      setError("Waiting for the live ride connection. Please try again shortly.");
      return;
    }
    setBusy(true);
    setError("");
    setRiderStartCode(null);
    try {
      const pickup = await readBrowserLocation();
      const rideRequest = buildRideRequest(pickup, {
        latitude: dropLatitude,
        longitude: dropLongitude,
        address: dropAddress,
      });
      const ride = await apiRequest("/api/v1/rides/request", "POST", rideRequest);
      setSelectedRide(ride);
      setRides((current) => upsertById(current, ride, "id"));
      setStatus("Searching for nearby drivers...");
    } catch (requestError) {
      setError(requestError.message);
    } finally {
      setBusy(false);
    }
  }

  async function cancelRide() {
    if (!selectedRide) return;
    setBusy(true);
    setError("");
    try {
      const ride = await apiRequest(`/api/v1/rides/${selectedRide.id}/cancel`, "POST");
      setSelectedRide(ride);
      setRides((current) => upsertById(current, ride, "id"));
      setRiderStartCode(null);
    } catch (requestError) {
      setError(requestError.message);
    } finally {
      setBusy(false);
    }
  }

  async function completeRide() {
    if (!selectedRide) return;
    setBusy(true);
    setError("");
    try {
      const ride = await apiRequest(`/api/v1/rides/${selectedRide.id}/complete`, "POST");
      setSelectedRide(ride);
      setRides((current) => upsertById(current, ride, "id"));
      setRiderStartCode(null);
    } catch (requestError) {
      setError(requestError.message);
    } finally {
      setBusy(false);
    }
  }

  async function signOut() {
    setBusy(true);
    setError("");
    stopUpdates();
    try {
      if (online) await apiRequest("/api/v1/drivers/me/online", "DELETE");
      await apiRequest("/logout", "POST");
      setOnline(false);
      setUser(null);
      setStatus("Signed out.");
    } catch (requestError) {
      setError(requestError.message);
    } finally {
      setBusy(false);
    }
  }

  if (user === undefined) {
    return <main className="shell"><p className="muted">{status}</p></main>;
  }

  return (
    <main className="shell">
      <header className="topbar">
        <a className="brand" href="/">MyUber</a>
        {user && (
          <div className="topbar-actions">
            <span className="account-label">{user.role || "Choose role"}</span>
            <button className="quiet-button" disabled={busy} onClick={signOut}>Sign out</button>
          </div>
        )}
      </header>

      <section className="panel">
        <p className="eyebrow">RIDE-SHARING MVP</p>
        <h1>{user ? `Hello, ${user.displayName || user.email}` : "Get moving."}</h1>
        <p className="muted">
          {user ? "Request a ride or make yourself available to drive." : "Sign in with Google to continue."}
        </p>

        {!user && (
          <a className="primary-button link-button" href="/oauth2/authorization/google">
            Continue with Google
          </a>
        )}

        {user && !user.role && (
          <div className="role-picker">
            <h2>How will you use MyUber?</h2>
            <div className="button-row">
              <button disabled={busy} onClick={() => chooseRole("RIDER")}>I need a ride</button>
              <button disabled={busy} onClick={() => chooseRole("DRIVER")}>I drive</button>
            </div>
          </div>
        )}

        {user?.role === "DRIVER" && (
          <section className="workflow">
            <div className="status-row">
              <span className={`status-dot ${online ? "active" : ""}`} />
              <strong>{status}</strong>
            </div>
            <p className="muted">
              Location is requested when you go online and refreshed every five seconds.
              Keep this page open to receive ride offers.
            </p>
            {online ? (
              <button className="secondary-button" disabled={busy} onClick={goOffline}>Go offline</button>
            ) : (
              <button className="primary-button" disabled={busy} onClick={goOnline}>
                {busy ? "Waiting for location..." : "Go online"}
              </button>
            )}

            {driverRide && (
              <div className="ride-card">
                <h2>Your accepted ride</h2>
                <RideSummary ride={driverRide} />
                {driverRide.status === "ACCEPTED" && (
                  <form className="inline-form" onSubmit={startAcceptedRide}>
                    <label>
                      Rider's six-digit start code
                      <input
                        inputMode="numeric"
                        autoComplete="one-time-code"
                        pattern="[0-9]{6}"
                        maxLength={6}
                        value={startCode}
                        onChange={(event) => setStartCode(event.target.value)}
                        required
                      />
                    </label>
                    <button className="primary-button" disabled={busy || startCode.length !== 6}>
                      Start ride
                    </button>
                  </form>
                )}
              </div>
            )}

            {online && (
              <div className="offer-list">
                <div className="section-heading">
                  <h2>Ride offers</h2>
                  <span>{offers.length}</span>
                </div>
                {!offers.length && <p className="muted">Waiting for nearby ride offers...</p>}
                {offers.map((offer) => (
                  <article className="offer-card" key={offer.rideId}>
                    <p><span>Pickup</span>{offer.pickupAddress}</p>
                    <p><span>Destination</span>{offer.dropAddress}</p>
                    <p className="muted">{Number(offer.distanceToPickupKm).toFixed(1)} km to pickup</p>
                    <div className="button-row">
                      <button className="primary-button" disabled={busy} onClick={() => acceptOffer(offer)}>
                        Accept
                      </button>
                      <button className="secondary-button" disabled={busy} onClick={() => declineOffer(offer)}>
                        Decline
                      </button>
                    </div>
                  </article>
                ))}
              </div>
            )}
          </section>
        )}

        {user?.role === "RIDER" && (
          <section className="workflow">
            <div className="status-row">
              <span className={`status-dot ${riderStreamReady ? "active" : ""}`} />
              <strong>{riderStreamReady ? "Live ride updates connected" : "Connecting to live ride updates..."}</strong>
            </div>
            <form className="ride-form" onSubmit={requestRide}>
              <h2>Where do you want to go?</h2>
              <p className="muted">
                Your current location is used as pickup when you press Find. Enter the destination coordinates.
              </p>
              <div className="field-grid">
                <label>
                  Destination latitude
                  <input
                    type="number"
                    min="-90"
                    max="90"
                    step="any"
                    value={dropLatitude}
                    onChange={(event) => setDropLatitude(event.target.value)}
                    required
                  />
                </label>
                <label>
                  Destination longitude
                  <input
                    type="number"
                    min="-180"
                    max="180"
                    step="any"
                    value={dropLongitude}
                    onChange={(event) => setDropLongitude(event.target.value)}
                    required
                  />
                </label>
              </div>
              <label>
                Destination name or address
                <input
                  value={dropAddress}
                  onChange={(event) => setDropAddress(event.target.value)}
                  placeholder="For example: Central Station"
                  required
                />
              </label>
              <button
                className="primary-button"
                disabled={busy || !riderStreamReady || (selectedRide && rideIsActive(selectedRide.status))}
              >
                {busy ? "Finding a driver..." : "Find a ride"}
              </button>
              {selectedRide && rideIsActive(selectedRide.status) && (
                <p className="muted">Finish or cancel your current ride before requesting another one.</p>
              )}
            </form>

            {selectedRide && (
              <div className="ride-card">
                <div className="section-heading">
                  <h2>Your ride</h2>
                  <span>{selectedRide.status.replaceAll("_", " ")}</span>
                </div>
                <RideSummary ride={selectedRide} />
                {riderStartCode && selectedRide.status === "ACCEPTED" && (
                  <div className="otp-card">
                    <span>Share this start code with your driver</span>
                    <strong>{riderStartCode}</strong>
                    <small>This code is only shown here. The driver needs it to start your ride.</small>
                  </div>
                )}
                {selectedRide.status === "MATCHING" && (
                  <p className="muted">Finding nearby drivers. Offers expire after 30 seconds.</p>
                )}
                {selectedRide.status === "NO_DRIVER_AVAILABLE" && (
                  <p className="notice">No driver is available right now. You can try again.</p>
                )}
                {selectedRide.status === "RIDE_STARTED" && (
                  <button className="primary-button" disabled={busy} onClick={completeRide}>End ride</button>
                )}
                {["MATCHING", "ACCEPTED"].includes(selectedRide.status) && (
                  <button className="secondary-button" disabled={busy} onClick={cancelRide}>Cancel ride</button>
                )}
              </div>
            )}

            {rides.length > 0 && (
              <details className="ride-history">
                <summary>Recent rides ({rides.length})</summary>
                {rides.map((ride) => (
                  <button
                    className="history-item"
                    key={ride.id}
                    onClick={() => {
                      setSelectedRide(ride);
                      setRiderStartCode(null);
                    }}
                  >
                    <span>{ride.dropAddress}</span>
                    <strong>{ride.status.replaceAll("_", " ")}</strong>
                  </button>
                ))}
              </details>
            )}
          </section>
        )}

        {error && <p className="error" role="alert">{error}</p>}
      </section>
      <footer>Location sharing stops when you go offline. Missed driver updates expire automatically.</footer>
    </main>
  );
}
