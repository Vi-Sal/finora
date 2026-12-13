import type { AppearanceSettings, FinoraTheme } from "./theme.types";

export const DEFAULT_APPEARANCE: AppearanceSettings = {
  theme: "GLACIER",
  appearance_mode: "SYSTEM",
  glass_intensity: "BALANCED",
  backgrounds: { GLACIER: "GLACIER_FLOW", RETRO_ARCADE: "RETRO_CLASSIC" },
  illustration_mode: "FULL",
  background_animation: "SYSTEM",
  motion_preference: "SYSTEM",
  interface_density: "COMFORTABLE",
  sidebar_mode: "REMEMBER",
  sidebar_collapsed: false,
  hide_balances_by_default: false,
};

export interface ThemeInfo {
  id: FinoraTheme;
  /** Value of `<html data-theme>`. */
  attr: string;
  name: string;
  description: string;
  glass: boolean;
  /** Palette swatches for previews: light, then dark. */
  palette: { light: string[]; dark: string[] };
  /** Browser chrome color (meta theme-color) for light and dark. */
  chrome: { light: string; dark: string };
}

export const THEMES: ThemeInfo[] = [
  {
    id: "GLACIER",
    attr: "glacier",
    name: "Glacier Liquid Glass",
    description: "Calm, premium glass over soft ambient light. The Finora default.",
    glass: true,
    palette: {
      light: ["#EAF4FF", "#38BDF8", "#2563EB", "#818CF8", "#0F172A"],
      dark: ["#080F1F", "#14243A", "#38BDF8", "#A5B4FC", "#F1F5F9"],
    },
    chrome: { light: "#eaf4ff", dark: "#080f1f" },
  },
  {
    id: "RETRO_ARCADE",
    attr: "retropop",
    name: "RetroPop",
    description: "Bold modern retro: solid surfaces, ink outlines, hard shadows and friendly mascots.",
    glass: false,
    palette: {
      light: ["#F0F2F4", "#2986B8", "#FF304F", "#FFD43B", "#78CBB4"],
      dark: ["#181C25", "#252B36", "#49A5D8", "#FFD43B", "#78CBB4"],
    },
    chrome: { light: "#2986b8", dark: "#181c25" },
  },
];

export const themeInfo = (id: FinoraTheme) => THEMES.find((t) => t.id === id) || THEMES[0];

export interface BackgroundInfo {
  id: string;
  name: string;
  description: string;
  /** CSS backgrounds for the preview tile (light, dark). */
  preview: { light: string; dark: string };
}

export const BACKGROUNDS: Record<FinoraTheme, BackgroundInfo[]> = {
  GLACIER: [
    {
      id: "GLACIER_FLOW",
      name: "Glacier Flow",
      description: "Ice blue and lavender glass ribbons.",
      preview: {
        light: "radial-gradient(circle at 20% 20%,#7dd3fc,transparent 55%),radial-gradient(circle at 85% 30%,#a5b4fc,transparent 50%),linear-gradient(135deg,#eaf4ff,#e0e7ff)",
        dark: "radial-gradient(circle at 20% 20%,#1d4ed8,transparent 55%),radial-gradient(circle at 85% 30%,#6366f1,transparent 50%),#080f1f",
      },
    },
    {
      id: "OCEAN_MIST",
      name: "Ocean Mist",
      description: "Soft cyan, white and blue light.",
      preview: {
        light: "radial-gradient(circle at 30% 80%,#67e8f9,transparent 55%),radial-gradient(circle at 80% 20%,#bae6fd,transparent 50%),#f0f9ff",
        dark: "radial-gradient(circle at 30% 80%,#0e7490,transparent 55%),radial-gradient(circle at 80% 20%,#0369a1,transparent 50%),#06131f",
      },
    },
    {
      id: "MIDNIGHT_WAVES",
      name: "Midnight Waves",
      description: "Deep navy with blue and violet waves.",
      preview: {
        light: "radial-gradient(circle at 70% 40%,#818cf8,transparent 55%),linear-gradient(160deg,#c7d2fe,#93c5fd)",
        dark: "radial-gradient(circle at 70% 40%,#4f46e5,transparent 50%),radial-gradient(circle at 10% 90%,#0ea5e9,transparent 45%),#050a18",
      },
    },
    {
      id: "CRYSTAL_BLOOM",
      name: "Crystal Bloom",
      description: "Subtle pink, blue and lavender light.",
      preview: {
        light: "radial-gradient(circle at 20% 30%,#fbcfe8,transparent 55%),radial-gradient(circle at 80% 70%,#c4b5fd,transparent 55%),#f5f3ff",
        dark: "radial-gradient(circle at 20% 30%,#9d174d,transparent 55%),radial-gradient(circle at 80% 70%,#5b21b6,transparent 55%),#0d0a1f",
      },
    },
    {
      id: "MINIMAL_FROST",
      name: "Minimal Frost",
      description: "Restrained, almost no decoration.",
      preview: {
        light: "linear-gradient(180deg,#f8fbff,#e9f1fb)",
        dark: "linear-gradient(180deg,#0d1626,#0a1220)",
      },
    },
    {
      id: "SOLID",
      name: "Solid",
      description: "A plain background color.",
      preview: { light: "#eef3f9", dark: "#0b1322" },
    },
  ],
  RETRO_ARCADE: [
    {
      id: "RETRO_CLASSIC",
      name: "Retro Classic",
      description: "Off-white with blue highlights and red brick details.",
      preview: {
        light: "repeating-linear-gradient(0deg,transparent 0 14px,#15191d22 14px 16px),linear-gradient(#ff304f 0 22%,#f0f2f4 22%)",
        dark: "linear-gradient(#ff6478 0 22%,#181c25 22%)",
      },
    },
    {
      id: "BLUE_SKY",
      name: "Blue Sky",
      description: "Bold blue sky with cartoon clouds and stars.",
      preview: {
        light: "radial-gradient(circle at 25% 30%,#fff 0 9%,transparent 10%),radial-gradient(circle at 35% 30%,#fff 0 11%,transparent 12%),linear-gradient(#2986b8 0 60%,#f0f2f4 60%)",
        dark: "radial-gradient(circle at 25% 30%,#dfe7ef 0 9%,transparent 10%),linear-gradient(#1d5f86 0 60%,#181c25 60%)",
      },
    },
    {
      id: "COMIC_PAPER",
      name: "Comic Paper",
      description: "Cream paper with soft halftone dots.",
      preview: {
        light: "radial-gradient(#15191d33 1.2px,transparent 1.6px) 0 0/8px 8px,#fff6e3",
        dark: "radial-gradient(#ffffff26 1.2px,transparent 1.6px) 0 0/8px 8px,#201c18",
      },
    },
    {
      id: "RETRO_MIDNIGHT",
      name: "Retro Midnight",
      description: "Dark night with blue, yellow and mint accents.",
      preview: {
        light: "radial-gradient(circle at 80% 20%,#ffd43b 0 6%,transparent 7%),radial-gradient(circle at 20% 70%,#78cbb4 0 8%,transparent 9%),#252b4a",
        dark: "radial-gradient(circle at 80% 20%,#ffd43b 0 6%,transparent 7%),radial-gradient(circle at 20% 70%,#78cbb4 0 8%,transparent 9%),#14172a",
      },
    },
    {
      id: "MINIMAL_POP",
      name: "Minimal Pop",
      description: "Clean surface with a few accents.",
      preview: {
        light: "radial-gradient(circle at 88% 14%,#ffd43b 0 6%,transparent 7%),#f0f2f4",
        dark: "radial-gradient(circle at 88% 14%,#ffd43b 0 6%,transparent 7%),#181c25",
      },
    },
    {
      id: "SOLID",
      name: "Solid",
      description: "A plain background color.",
      preview: { light: "#f0f2f4", dark: "#181c25" },
    },
  ],
};

/** The concrete background for a theme (THEME_DEFAULT resolves to the theme's first preset). */
export function resolvedBackground(s: AppearanceSettings, theme: FinoraTheme = s.theme) {
  const id = s.backgrounds[theme];
  return !id || id === "THEME_DEFAULT" ? BACKGROUNDS[theme][0].id : id;
}
