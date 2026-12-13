// Finora 2.0: paint the cached appearance before the app starts (no white flash, no Glacier flash
// before RetroPop). Same-origin file, so the Content Security Policy stays unchanged. Mirrors
// applyToDocument() in src/themes/appearance.ts; display settings only.
try {
  var root = document.documentElement,
    raw = localStorage.getItem("finora-appearance"),
    s = raw ? JSON.parse(raw) : { appearance_mode: (localStorage.getItem("finora-theme") || "system").toUpperCase() },
    mq = function (q) { return window.matchMedia && matchMedia(q).matches; },
    retro = s.theme === "RETRO_ARCADE",
    mode = s.appearance_mode === "DARK" || (s.appearance_mode !== "LIGHT" && mq("(prefers-color-scheme: dark)")) ? "dark" : "light",
    reduce = s.motion_preference === "REDUCED" || (s.motion_preference !== "STANDARD" && mq("(prefers-reduced-motion: reduce)")),
    bgs = s.backgrounds || {},
    bg = (retro ? bgs.RETRO_ARCADE : bgs.GLACIER) || "THEME_DEFAULT";
  if (bg === "THEME_DEFAULT") bg = retro ? "RETRO_CLASSIC" : "GLACIER_FLOW";
  root.dataset.theme = retro ? "retropop" : "glacier";
  root.dataset.appearance = mode;
  root.dataset.glass = retro ? "off" : String(s.glass_intensity || "BALANCED").toLowerCase();
  root.dataset.background = bg.toLowerCase().replace(/_/g, "-");
  root.dataset.illustrations = String(s.illustration_mode || "FULL").toLowerCase();
  root.dataset.bgMotion = !reduce && (s.background_animation === "ON" || (s.background_animation !== "OFF" && !mq("(prefers-reduced-motion: reduce)"))) ? "on" : "off";
  root.dataset.reduce = String(reduce);
  root.dataset.density = String(s.interface_density || "COMFORTABLE").toLowerCase();
  root.dataset.privacy = String(!!s.hide_balances_by_default);
  root.style.colorScheme = mode;
  var chrome = retro ? (mode === "dark" ? "#181c25" : "#2986b8") : mode === "dark" ? "#080f1f" : "#eaf4ff";
  document.querySelector('meta[name="theme-color"]').setAttribute("content", chrome);
} catch (e) {}
