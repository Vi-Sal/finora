import { Cloud, Stars } from "./Illustrations";

/**
 * Finora 2.0 ambient background: one fixed, non-interactive layer behind the whole app (auth,
 * shells, demo). It is static markup; the active theme, wallpaper preset, light/dark, motion and
 * illustration settings on `<html>` decide (in CSS) what shows and how it is colored. No images
 * are fetched, nothing intercepts pointer events, and it never affects layout or scrolling.
 */
export function FinoraAmbientBackground() {
  return (
    <div className="ambient" aria-hidden="true">
      {/* Glacier: light pools and liquid-glass ribbons */}
      <div className="glacier-layer">
        <i className="orb orb-a" />
        <i className="orb orb-b" />
        <i className="orb orb-c" />
        <svg className="ribbons" viewBox="0 0 1600 1000" preserveAspectRatio="xMidYMid slice" focusable="false">
          <defs>
            <linearGradient id="rib-1" x1="0" y1="0" x2="1" y2="1">
              <stop offset="0" style={{ stopColor: "var(--rib-a)" }} />
              <stop offset=".55" style={{ stopColor: "var(--rib-b)" }} />
              <stop offset="1" style={{ stopColor: "var(--rib-c)" }} />
            </linearGradient>
            <linearGradient id="rib-2" x1="1" y1="0" x2="0" y2="1">
              <stop offset="0" style={{ stopColor: "var(--rib-c)" }} />
              <stop offset="1" style={{ stopColor: "var(--rib-a)" }} />
            </linearGradient>
            <linearGradient id="rib-gloss" x1="0" y1="0" x2="0" y2="1">
              <stop offset="0" stopColor="#fff" stopOpacity=".85" />
              <stop offset="1" stopColor="#fff" stopOpacity="0" />
            </linearGradient>
          </defs>
          <g className="ribbon r1">
            <path
              d="M-120 760 C 220 620 420 860 700 700 C 960 552 1040 300 1300 260 C 1460 236 1600 300 1720 380 L 1720 520 C 1580 430 1460 400 1330 430 C 1100 482 1020 720 760 860 C 480 1010 240 820 -120 940 Z"
              fill="url(#rib-1)"
            />
            <path
              d="M-120 760 C 220 620 420 860 700 700 C 960 552 1040 300 1300 260 C 1460 236 1600 300 1720 380"
              fill="none"
              stroke="url(#rib-gloss)"
              strokeWidth="3"
            />
          </g>
          <g className="ribbon r2">
            <path
              d="M1720 120 C 1420 180 1300 60 1060 170 C 860 262 760 470 520 520 C 340 556 160 470 -120 560 L -120 640 C 180 560 360 640 560 600 C 820 548 920 340 1110 262 C 1330 172 1460 280 1720 220 Z"
              fill="url(#rib-2)"
            />
            <path
              d="M1720 120 C 1420 180 1300 60 1060 170 C 860 262 760 470 520 520 C 340 556 160 470 -120 560"
              fill="none"
              stroke="url(#rib-gloss)"
              strokeWidth="2"
            />
          </g>
        </svg>
        <i className="frost-noise" />
      </div>
      {/* RetroPop: flat color fields, bricks, clouds, stars and halftone */}
      <div className="retro-layer">
        <i className="retro-band" />
        <i className="retro-bricks" />
        <i className="retro-halftone" />
        <i className="retro-dot dot-a" />
        <i className="retro-dot dot-b" />
        <Cloud className="cloud-a" width={190} />
        <Cloud className="cloud-b" width={130} />
        <Stars className="stars-a" />
        <Stars className="stars-b" />
      </div>
    </div>
  );
}
