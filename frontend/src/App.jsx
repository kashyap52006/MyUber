import { useCallback, useEffect, useRef, useState } from "react";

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
    const message = await response.text();
    throw new Error(message || `Request failed (${response.status}).`);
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
        const message =
          error.code === error.PERMISSION_DENIED
            ? "Location permission is required to go online."
            : "Could not read your location. Please try again.";
        reject(new Error(message));
      },
      { enableHighAccuracy: true, maximumAge: 0, timeout: 15000 },
    );
  });
}

export default function App() {
  const [user, setUser] = useState(undefined);
  const [busy, setBusy] = useState(false);
  const [online, setOnline] = useState(false);
  const [status, setStatus] = useState("Checking sign-in…");
  const [error, setError] = useState("");
  const timer = useRef(null);
  const updateInProgress = useRef(false);

  const stopUpdates = useCallback(() => {
    if (timer.current !== null) {
      window.clearInterval(timer.current);
      timer.current = null;
    }
    updateInProgress.current = false;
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
      setStatus("Online — location updated.");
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
      await apiRequest("/api/v1/drivers/me/location", "POST", firstLocation);
      setOnline(true);
      setStatus("Online — location updates every five seconds.");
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
      setStatus("You are offline.");
    } catch (requestError) {
      setError(requestError.message);
      setStatus("Could not confirm offline status.");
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
          <button className="quiet-button" disabled={busy} onClick={signOut}>
            Sign out
          </button>
        )}
      </header>

      <section className="panel">
        <p className="eyebrow">RIDE-SHARING MVP</p>
        <h1>{user ? `Hello, ${user.displayName || user.email}` : "Get moving."}</h1>
        <p className="muted">
          {user
            ? "This first screen covers account setup and driver availability."
            : "Sign in with Google to continue as a rider or driver."}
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
          <div className="driver-card">
            <div className="status-row">
              <span className={`status-dot ${online ? "active" : ""}`} />
              <span>{status}</span>
            </div>
            <p className="muted">
              Location is requested only when you choose to go online. Stop sharing at any time.
            </p>
            {online ? (
              <button className="secondary-button" disabled={busy} onClick={goOffline}>
                Go offline
              </button>
            ) : (
              <button className="primary-button" disabled={busy} onClick={goOnline}>
                {busy ? "Waiting for location…" : "Go online"}
              </button>
            )}
          </div>
        )}

        {user?.role === "RIDER" && (
          <div className="notice">
            Rider sign-in is ready. Ride requests will be added in the next workflow step.
          </div>
        )}

        {error && <p className="error" role="alert">{error}</p>}
      </section>
      <footer>Location sharing stops when you go offline. Missed updates expire automatically.</footer>
    </main>
  );
}
