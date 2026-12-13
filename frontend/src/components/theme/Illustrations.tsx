/**
 * Original Finora RetroPop illustrations (Finora 2.0): vintage rubber-hose cartoon mascots drawn
 * as inline SVG. All artwork is original to Finora; no external resources, no scripts. Decorative
 * only: every illustration is `aria-hidden`, so meaning is always carried by text.
 *
 * Mascots: Wallet Buddy (wallets/balances), Penny (savings), Budget Buddy (budgets/spending),
 * Healthy Heart (Financial Health).
 */
import type { CSSProperties, ReactElement } from "react";

const INK = "var(--mascot-ink, #15191d)";
const C = {
  blue: "#2986B8",
  blueLight: "#5BB2E0",
  red: "#FF304F",
  yellow: "#FFD43B",
  yellowDeep: "#E8B400",
  mint: "#78CBB4",
  mintDeep: "#4FAE93",
  white: "#FFFFFF",
  screen: "#EAF7F2",
  pink: "#FF8FA0",
};

export type MascotName = "wallet" | "penny" | "budget" | "heart";
export type Mood = "happy" | "worried" | "cheer";

/* ----------------------------------------------------------------- shared parts */

function Eye({ x, y, look = 1 }: { x: number; y: number; look?: number }) {
  return (
    <g>
      <ellipse cx={x} cy={y} rx="9" ry="13" fill={C.white} stroke={INK} strokeWidth="4" />
      <ellipse cx={x + 2 * look} cy={y + 2} rx="5" ry="8" fill={INK} />
      {/* classic pie-cut highlight */}
      <path d={`M${x + 2 * look} ${y - 4} l3 -3 l1 5 z`} fill={C.white} />
    </g>
  );
}

function Face({ x, y, mood = "happy", gap = 26 }: { x: number; y: number; mood?: Mood; gap?: number }) {
  const l = x - gap / 2,
    r = x + gap / 2;
  return (
    <g>
      <Eye x={l} y={y} />
      <Eye x={r} y={y} />
      <ellipse cx={l - 9} cy={y + 17} rx="5" ry="3" fill={C.pink} opacity=".75" />
      <ellipse cx={r + 9} cy={y + 17} rx="5" ry="3" fill={C.pink} opacity=".75" />
      {mood === "worried" ? (
        <path
          d={`M${x - 11} ${y + 24} q5 -6 11 0 q6 6 11 0`}
          fill="none"
          stroke={INK}
          strokeWidth="4"
          strokeLinecap="round"
        />
      ) : (
        <g>
          <path
            d={`M${x - 14} ${y + 16} Q${x} ${y + (mood === "cheer" ? 40 : 34)} ${x + 14} ${y + 16} Z`}
            fill={INK}
            stroke={INK}
            strokeWidth="3"
            strokeLinejoin="round"
          />
          <ellipse cx={x} cy={y + (mood === "cheer" ? 30 : 26)} rx="6" ry="3.6" fill={C.pink} />
        </g>
      )}
    </g>
  );
}

/** A rubber-hose limb: one smooth curve with round ends. */
function Hose({ d }: { d: string }) {
  return <path d={d} fill="none" stroke={INK} strokeWidth="7" strokeLinecap="round" />;
}

/** Four-fingered white cartoon glove; `wave` raises two fingers. */
function Glove({ x, y, rotate = 0, wave = false }: { x: number; y: number; rotate?: number; wave?: boolean }) {
  return (
    <g transform={`translate(${x} ${y}) rotate(${rotate})`} strokeLinejoin="round">
      {wave && (
        <>
          <rect x="-8" y="-26" width="8" height="20" rx="4" fill={C.white} stroke={INK} strokeWidth="3.5" />
          <rect x="1" y="-28" width="8" height="22" rx="4" fill={C.white} stroke={INK} strokeWidth="3.5" />
        </>
      )}
      <circle r="12" fill={C.white} stroke={INK} strokeWidth="4" />
      <ellipse cx="-11" cy="-2" rx="5" ry="7" fill={C.white} stroke={INK} strokeWidth="3.5" transform="rotate(-25 -11 -2)" />
      <path d="M-4 -4 v6 M3 -4 v6" stroke={INK} strokeWidth="2.5" strokeLinecap="round" />
      <rect x="-9" y="10" width="18" height="7" rx="3.5" fill={C.white} stroke={INK} strokeWidth="3.5" />
    </g>
  );
}

/** Rounded cartoon shoe pointing left (-1) or right (1). */
function Shoe({ x, y, dir = 1, color = C.red }: { x: number; y: number; dir?: 1 | -1; color?: string }) {
  return (
    <g transform={`translate(${x} ${y}) scale(${dir} 1)`} strokeLinejoin="round">
      <path d="M-12 -10 C -12 -20 6 -20 10 -12 C 22 -12 28 -4 26 4 L -14 4 C -18 4 -18 -6 -12 -10 Z" fill={color} stroke={INK} strokeWidth="4" />
      <path d="M-15 4 H 27 a4 4 0 0 1 -4 6 H -12 a4 4 0 0 1 -3 -6 Z" fill={C.white} stroke={INK} strokeWidth="3.5" />
      <circle cx="4" cy="-9" r="2.6" fill={C.white} />
    </g>
  );
}

function Ground({ cx = 100, w = 62 }: { cx?: number; w?: number }) {
  return <ellipse cx={cx} cy="210" rx={w} ry="7" fill={INK} opacity=".14" />;
}

export function Sparkle({ x, y, s = 1, color = C.yellow }: { x: number; y: number; s?: number; color?: string }) {
  return (
    <path
      transform={`translate(${x} ${y}) scale(${s})`}
      d="M0 -10 C1.5 -2 2 -1.5 10 0 C2 1.5 1.5 2 0 10 C-1.5 2 -2 1.5 -10 0 C-2 -1.5 -1.5 -2 0 -10 Z"
      fill={color}
      stroke={INK}
      strokeWidth="2.5"
      strokeLinejoin="round"
    />
  );
}

/* ----------------------------------------------------------------- mascots */

function WalletBuddy({ mood }: { mood: Mood }) {
  return (
    <>
      <Ground />
      <Hose d="M78 150 C 76 170 70 180 72 192" />
      <Hose d="M122 150 C 126 170 132 180 130 192" />
      <Shoe x={64} y={198} dir={-1} />
      <Shoe x={138} y={198} />
      {/* a bill peeking out of the wallet */}
      <g transform="rotate(-8 96 40)">
        <rect x="58" y="22" width="78" height="34" rx="4" fill={C.mint} stroke={INK} strokeWidth="4" />
        <circle cx="97" cy="38" r="8" fill="none" stroke={INK} strokeWidth="3" />
      </g>
      <rect x="38" y="44" width="124" height="108" rx="18" fill={C.blue} stroke={INK} strokeWidth="5" />
      <rect x="47" y="53" width="106" height="90" rx="12" fill="none" stroke={C.white} strokeWidth="2.5" strokeDasharray="6 6" opacity=".7" />
      <path d="M120 74 H 168 a10 10 0 0 1 10 10 V 108 a10 10 0 0 1 -10 10 H 120 Z" fill={C.blueLight} stroke={INK} strokeWidth="5" strokeLinejoin="round" />
      <circle cx="160" cy="96" r="7" fill={C.yellow} stroke={INK} strokeWidth="3.5" />
      <Face x={84} y={90} mood={mood} />
      <Hose d="M40 112 C 22 104 14 84 20 64" />
      <Glove x={22} y={56} rotate={-10} wave />
      <Hose d="M160 128 C 176 136 184 148 182 160" />
      <Glove x={182} y={166} rotate={160} />
    </>
  );
}

function Penny({ mood }: { mood: Mood }) {
  const ticks = Array.from({ length: 24 }, (_, i) => (i * 360) / 24);
  return (
    <>
      <Ground />
      <Hose d="M84 146 C 80 166 74 178 74 192" />
      <Hose d="M116 146 C 122 166 128 178 128 192" />
      <Shoe x={66} y={198} dir={-1} color={C.blue} />
      <Shoe x={136} y={198} color={C.blue} />
      <Hose d="M48 96 C 30 90 22 72 26 54" />
      <Glove x={28} y={46} rotate={-8} wave />
      <Hose d="M152 96 C 170 96 178 82 176 64" />
      <Glove x={176} y={56} rotate={10} />
      <circle cx="100" cy="92" r="60" fill={C.yellow} stroke={INK} strokeWidth="5" />
      <g stroke={C.yellowDeep} strokeWidth="3" strokeLinecap="round">
        {ticks.map((a) => (
          <path key={a} d="M100 37 v6" transform={`rotate(${a} 100 92)`} />
        ))}
      </g>
      <circle cx="100" cy="92" r="44" fill="none" stroke={C.yellowDeep} strokeWidth="3.5" />
      <path d="M66 62 A 44 44 0 0 1 98 48" fill="none" stroke={C.white} strokeWidth="5" strokeLinecap="round" opacity=".85" />
      <Face x={100} y={84} mood={mood} />
      <Sparkle x={168} y={24} s={0.9} />
      <Sparkle x={30} y={138} s={0.7} color={C.mint} />
    </>
  );
}

function BudgetBuddy({ mood }: { mood: Mood }) {
  const keys = [0, 1, 2].flatMap((r) => [0, 1, 2].map((c) => [c, r] as const));
  return (
    <>
      <Ground />
      <Hose d="M82 154 C 80 172 72 182 72 192" />
      <Hose d="M118 154 C 122 172 130 182 130 192" />
      <Shoe x={64} y={198} dir={-1} color={C.yellow} />
      <Shoe x={138} y={198} color={C.yellow} />
      <Hose d="M50 100 C 30 100 20 84 24 64" />
      <Glove x={26} y={56} rotate={-6} wave />
      <Hose d="M150 108 C 168 112 178 126 176 142" />
      <Glove x={176} y={150} rotate={170} />
      <rect x="48" y="26" width="104" height="132" rx="16" fill={C.red} stroke={INK} strokeWidth="5" />
      <rect x="60" y="38" width="80" height="52" rx="8" fill={C.screen} stroke={INK} strokeWidth="4" />
      <Face x={100} y={56} mood={mood} gap={24} />
      {keys.map(([c, r]) => (
        <rect
          key={`${c}${r}`}
          x={62 + c * 26}
          y={98 + r * 18}
          width="20"
          height="12"
          rx="3.5"
          fill={c === 2 && r === 2 ? C.yellow : C.white}
          stroke={INK}
          strokeWidth="3"
        />
      ))}
      <Sparkle x={172} y={28} s={0.8} />
    </>
  );
}

function HealthyHeart({ mood }: { mood: Mood }) {
  return (
    <>
      <Ground />
      <Hose d="M86 150 C 84 168 76 180 74 192" />
      <Hose d="M114 150 C 118 168 126 180 128 192" />
      <Shoe x={66} y={198} dir={-1} />
      <Shoe x={136} y={198} />
      {/* flexing arms: healthy habits */}
      <Hose d="M44 92 C 24 96 14 78 22 58" />
      <Glove x={24} y={50} rotate={-20} />
      <Hose d="M156 92 C 176 96 186 78 178 58" />
      <Glove x={176} y={50} rotate={200} />
      <path
        d="M100 162 C 40 124 26 86 46 60 C 64 38 90 44 100 66 C 110 44 136 38 154 60 C 174 86 160 124 100 162 Z"
        fill={C.mint}
        stroke={INK}
        strokeWidth="5"
        strokeLinejoin="round"
      />
      <path d="M58 70 C 62 58 72 54 80 56" fill="none" stroke={C.white} strokeWidth="5" strokeLinecap="round" opacity=".8" />
      <Face x={100} y={84} mood={mood} gap={24} />
      <path d="M62 128 h16 l7 -11 l9 20 l7 -13 h36" fill="none" stroke={C.white} strokeWidth="4" strokeLinecap="round" strokeLinejoin="round" />
      <Sparkle x={160} y={20} s={0.9} />
      <Sparkle x={36} y={24} s={0.6} color={C.red} />
    </>
  );
}

const DRAW: Record<MascotName, (p: { mood: Mood }) => ReactElement> = {
  wallet: WalletBuddy,
  penny: Penny,
  budget: BudgetBuddy,
  heart: HealthyHeart,
};

export const MASCOT_NAMES: Record<MascotName, string> = {
  wallet: "Wallet Buddy",
  penny: "Penny",
  budget: "Budget Buddy",
  heart: "Healthy Heart",
};

/**
 * A RetroPop mascot. Rendered only in RetroPop (CSS hides `.mascot` elsewhere) and hidden when
 * illustrations are off; `decor` mascots are also hidden in "minimal" mode.
 */
export function Mascot({
  name,
  mood = "happy",
  size = 140,
  decor = false,
  className = "",
  style,
}: {
  name: MascotName;
  mood?: Mood;
  size?: number;
  decor?: boolean;
  className?: string;
  style?: CSSProperties;
}) {
  const Draw = DRAW[name];
  return (
    <svg
      className={`mascot mascot-${name}${decor ? " decor" : ""}${className ? " " + className : ""}`}
      viewBox="0 0 200 220"
      width={size}
      height={(size * 220) / 200}
      aria-hidden="true"
      focusable="false"
      style={style}
    >
      <Draw mood={mood} />
    </svg>
  );
}

/* ----------------------------------------------------------------- decorations */

export function Cloud({ className = "", width = 160 }: { className?: string; width?: number }) {
  return (
    <svg className={"retro-cloud " + className} viewBox="0 0 160 80" width={width} aria-hidden="true" focusable="false">
      <path
        d="M24 66 C 6 66 4 44 20 40 C 18 22 40 14 52 26 C 58 8 90 6 98 26 C 112 14 136 22 132 42 C 152 44 154 66 136 66 Z"
        fill="var(--cloud, #fff)"
        stroke={INK}
        strokeWidth="4"
        strokeLinejoin="round"
      />
      <path d="M40 54 C 52 58 64 58 74 54" fill="none" stroke={INK} strokeWidth="3" strokeLinecap="round" opacity=".25" />
    </svg>
  );
}

export function Stars({ className = "" }: { className?: string }) {
  return (
    <svg className={"retro-stars " + className} viewBox="0 0 120 80" width="120" aria-hidden="true" focusable="false">
      <Sparkle x={20} y={24} s={1} />
      <Sparkle x={84} y={14} s={0.6} color={C.mint} />
      <Sparkle x={100} y={60} s={0.85} color={C.red} />
      <Sparkle x={46} y={64} s={0.5} color={C.blueLight} />
    </svg>
  );
}
