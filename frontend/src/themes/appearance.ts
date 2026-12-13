import { create } from "zustand";
import { api } from "../services/api";
import type { AppearancePatch, AppearanceSettings } from "./theme.types";
import { DEFAULT_APPEARANCE, resolvedBackground, themeInfo } from "./theme.registry";

/**
 * Finora 2.0 appearance store.
 *
 * - Applies settings to `<html>` data attributes immediately (no reload).
 * - Caches the last applied settings in localStorage (`finora-appearance`) so `/appearance.js`
 *   can paint the right theme before React starts. Only display settings are cached: no
 *   financial data, no identifiers, no secrets.
 * - When signed in (`remote`), persists changes to `/account/appearance`. Each write carries a
 *   sequence number; a response is applied only if it belongs to the latest write, so a slow older
 *   response can never overwrite a newer choice. Server snapshots (from /auth/me) are ignored while
 *   writes are in flight.
 */
export const CACHE_KEY = "finora-appearance";
const LEGACY_KEY = "finora-theme";

const dark = () => typeof matchMedia === "function" && matchMedia("(prefers-color-scheme: dark)").matches;
const reducedMotion = () =>
  typeof matchMedia === "function" && matchMedia("(prefers-reduced-motion: reduce)").matches;

export function normalize(input: unknown): AppearanceSettings {
  const v = (input && typeof input === "object" ? input : {}) as Partial<AppearanceSettings>;
  return {
    ...DEFAULT_APPEARANCE,
    ...v,
    backgrounds: { ...DEFAULT_APPEARANCE.backgrounds, ...(v.backgrounds || {}) },
  };
}

export function readCache(): AppearanceSettings {
  try {
    const raw = localStorage.getItem(CACHE_KEY);
    if (raw) return normalize(JSON.parse(raw));
    // Before 2.0 only light/dark/system was stored.
    const legacy = localStorage.getItem(LEGACY_KEY);
    if (legacy === "light" || legacy === "dark" || legacy === "system")
      return normalize({ appearance_mode: legacy.toUpperCase() });
  } catch {
    /* private mode or corrupt cache: defaults */
  }
  return { ...DEFAULT_APPEARANCE };
}

function writeCache(s: AppearanceSettings) {
  try {
    localStorage.setItem(CACHE_KEY, JSON.stringify(s));
    localStorage.setItem(LEGACY_KEY, s.appearance_mode.toLowerCase());
  } catch {
    /* ignore */
  }
}

/** Resolved light/dark for the current settings. */
export const resolvedMode = (s: AppearanceSettings) =>
  s.appearance_mode === "SYSTEM" ? (dark() ? "dark" : "light") : s.appearance_mode === "DARK" ? "dark" : "light";

/** Writes the settings to `<html>`; CSS does the rest. */
export function applyToDocument(s: AppearanceSettings) {
  const root = document.documentElement,
    info = themeInfo(s.theme),
    mode = resolvedMode(s),
    reduce =
      s.motion_preference === "REDUCED" || (s.motion_preference === "SYSTEM" && reducedMotion()),
    bgMotion =
      !reduce && (s.background_animation === "ON" || (s.background_animation === "SYSTEM" && !reducedMotion()));
  root.dataset.theme = info.attr;
  root.dataset.appearance = mode;
  root.dataset.glass = info.glass ? s.glass_intensity.toLowerCase() : "off";
  root.dataset.background = resolvedBackground(s).toLowerCase().replaceAll("_", "-");
  root.dataset.illustrations = s.illustration_mode.toLowerCase();
  root.dataset.bgMotion = bgMotion ? "on" : "off";
  root.dataset.reduce = String(reduce);
  root.dataset.density = s.interface_density.toLowerCase();
  root.style.colorScheme = mode;
  const color = mode === "dark" ? info.chrome.dark : info.chrome.light;
  document.querySelectorAll('meta[name="theme-color"]').forEach((m) => m.setAttribute("content", color));
}

type State = {
  settings: AppearanceSettings;
  /** Signed in: changes are saved to the account. */
  remote: boolean;
  pending: number;
  seq: number;
  error: string;
  setRemote: (v: boolean) => void;
  /** Applies a server snapshot (e.g. from /auth/me) unless local writes are in flight. */
  hydrate: (server: unknown) => void;
  update: (patch: AppearancePatch) => Promise<void>;
  reset: () => Promise<void>;
};

function merge(s: AppearanceSettings, patch: AppearancePatch): AppearanceSettings {
  return normalize({ ...s, ...patch, backgrounds: { ...s.backgrounds, ...(patch.backgrounds || {}) } });
}

export const useAppearance = create<State>((set, get) => {
  const commit = (settings: AppearanceSettings) => {
    applyToDocument(settings);
    writeCache(settings);
    set({ settings });
  };
  const persist = async (request: () => Promise<unknown>) => {
    const seq = get().seq + 1;
    set({ seq, pending: get().pending + 1, error: "" });
    try {
      const saved = await request();
      if (seq === get().seq) commit(normalize(saved));
    } catch {
      if (seq === get().seq)
        set({ error: "Couldn't save your appearance. It's applied on this device; try again later." });
    } finally {
      set({ pending: Math.max(0, get().pending - 1) });
    }
  };
  return {
    settings: readCache(),
    remote: false,
    pending: 0,
    seq: 0,
    error: "",
    setRemote: (remote) => set({ remote }),
    hydrate: (server) => {
      if (!server || get().pending > 0) return;
      commit(normalize(server));
    },
    update: async (patch) => {
      commit(merge(get().settings, patch));
      if (get().remote) await persist(() => api("/account/appearance", "PATCH", patch));
    },
    reset: async () => {
      commit({ ...DEFAULT_APPEARANCE });
      if (get().remote) await persist(() => api("/account/appearance/reset", "POST", {}));
    },
  };
});

/** Re-applies on system light/dark or reduced-motion changes and pauses ambient motion when hidden. */
export function watchSystem() {
  const reapply = () => applyToDocument(useAppearance.getState().settings);
  const queries = ["(prefers-color-scheme: dark)", "(prefers-reduced-motion: reduce)"].map((q) => matchMedia(q));
  queries.forEach((q) => q.addEventListener("change", reapply));
  const visibility = () => (document.documentElement.dataset.pageHidden = String(document.hidden));
  document.addEventListener("visibilitychange", visibility);
  reapply();
  return () => {
    queries.forEach((q) => q.removeEventListener("change", reapply));
    document.removeEventListener("visibilitychange", visibility);
  };
}
