import { useState } from "react";
import { Link } from "react-router-dom";
import { ShieldCheck, Layers3 } from "lucide-react";
import { Brand, ThemeSwitch } from "../../components/glass/System";
export default function Login() {
  const [busy, setBusy] = useState(false);
  const error = new URLSearchParams(location.search).get("auth");
  return (
    <main className="login">
      <header className="login-header">
        <Brand />
        <ThemeSwitch />
      </header>
      <div className="login-stage">
        <section className="glacier-scene">
          <div className="scene-title">
            <h1>
              Your money.
              <br />
              Your goals.
              <br />
              <em>Your future.</em>
            </h1>
          </div>
        </section>
        <section className="login-content">
          <img className="login-icon" src="/brand/icon.svg" alt="" />
          <h2>Welcome to Finora</h2>
          <p>
            Your wallets, spending, and savings.
            <br />
            Together in one private space.
          </p>
          {error && (
            <div className="error" role="alert">
              {error === "denied"
                ? "Sign-in was declined. Use an authorized Google account."
                : "Your session expired. Sign in again."}
            </div>
          )}
          <a
            className="google"
            href="/oauth2/authorization/google"
            onClick={() => setBusy(true)}
          >
            <img src="/brand/google-g.png" alt="" />
            {busy ? "Opening Google…" : "Continue with Google"}
          </a>
          <Link to="/demo" className="demo-link">
            <Layers3 size={16} /> Explore demo
          </Link>
          <div className="login-security">
            <ShieldCheck size={16} /> Private and secure by design
          </div>
        </section>
      </div>
      <footer className="login-footer">
        <span>Finora Personal Finance</span>
        <span>Your financial data belongs to you.</span>
      </footer>
    </main>
  );
}
