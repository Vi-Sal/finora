import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

const api = vi.fn();
vi.mock("../services/api", () => ({ api: (...args: unknown[]) => api(...args) }));

const { useAppearance, readCache, CACHE_KEY, applyToDocument, normalize } = await import("./appearance");
const { DEFAULT_APPEARANCE } = await import("./theme.registry");

const html = () => document.documentElement.dataset;

beforeEach(() => {
  Object.defineProperty(window, "matchMedia", {
    value: () => ({ matches: false, addEventListener() {}, removeEventListener() {} }),
    configurable: true,
  });
  localStorage.clear();
  api.mockReset();
  useAppearance.setState({ settings: { ...DEFAULT_APPEARANCE }, remote: false, pending: 0, seq: 0, error: "" });
});
afterEach(() => vi.useRealTimers());

describe("appearance store", () => {
  it("defaults to Glacier with balanced glass", () => {
    expect(readCache().theme).toBe("GLACIER");
    applyToDocument(readCache());
    expect(html().theme).toBe("glacier");
    expect(html().glass).toBe("balanced");
    expect(html().background).toBe("glacier-flow");
  });

  it("reads the pre-2.0 light/dark key", () => {
    localStorage.setItem("finora-theme", "dark");
    expect(readCache().appearance_mode).toBe("DARK");
    expect(readCache().theme).toBe("GLACIER");
  });

  it("ignores a corrupt cache", () => {
    localStorage.setItem(CACHE_KEY, "{not json");
    expect(readCache()).toEqual(DEFAULT_APPEARANCE);
  });

  it("applies RetroPop immediately, turns glass off and remembers backgrounds per theme", async () => {
    await useAppearance.getState().update({ theme: "RETRO_ARCADE", backgrounds: { RETRO_ARCADE: "COMIC_PAPER" } });
    expect(html().theme).toBe("retropop");
    expect(html().glass).toBe("off");
    expect(html().background).toBe("comic-paper");
    expect(api).not.toHaveBeenCalled(); // signed out: device only
    await useAppearance.getState().update({ theme: "GLACIER" });
    expect(html().background).toBe("glacier-flow");
    expect(useAppearance.getState().settings.backgrounds.RETRO_ARCADE).toBe("COMIC_PAPER");
  });

  it("caches display settings only", async () => {
    await useAppearance.getState().update({ appearance_mode: "DARK" });
    const cached = JSON.parse(localStorage.getItem(CACHE_KEY)!);
    expect(Object.keys(cached).sort()).toEqual(Object.keys(normalize({})).sort());
    expect(localStorage.getItem("finora-theme")).toBe("dark");
  });

  it("never lets a slow older response overwrite a newer choice", async () => {
    useAppearance.setState({ remote: true });
    let first!: (v: unknown) => void;
    api
      .mockImplementationOnce(() => new Promise((r) => (first = r)))
      .mockImplementationOnce(async () => normalize({ theme: "RETRO_ARCADE", version: 3 }));
    const a = useAppearance.getState().update({ theme: "GLACIER", glass_intensity: "IMMERSIVE" });
    const b = useAppearance.getState().update({ theme: "RETRO_ARCADE" });
    await b;
    first(normalize({ theme: "GLACIER", version: 2 }));
    await a;
    expect(useAppearance.getState().settings.theme).toBe("RETRO_ARCADE");
    expect(html().theme).toBe("retropop");
    expect(useAppearance.getState().pending).toBe(0);
  });

  it("ignores a server snapshot while a save is in flight", () => {
    useAppearance.setState({ pending: 1, settings: normalize({ theme: "RETRO_ARCADE" }) });
    useAppearance.getState().hydrate({ theme: "GLACIER" });
    expect(useAppearance.getState().settings.theme).toBe("RETRO_ARCADE");
    useAppearance.setState({ pending: 0 });
    useAppearance.getState().hydrate({ theme: "GLACIER" });
    expect(useAppearance.getState().settings.theme).toBe("GLACIER");
  });

  it("keeps the local choice and reports an error when saving fails", async () => {
    useAppearance.setState({ remote: true });
    api.mockRejectedValueOnce(new Error("offline"));
    await useAppearance.getState().update({ appearance_mode: "DARK" });
    expect(html().appearance).toBe("dark");
    expect(useAppearance.getState().error).toMatch(/Couldn't save/);
  });

  it("reduced motion stops background animation", async () => {
    await useAppearance.getState().update({ motion_preference: "REDUCED", background_animation: "ON" });
    expect(html().reduce).toBe("true");
    expect(html().bgMotion).toBe("off");
  });
});
