/** Finora 2.0 appearance model. Values mirror the backend (`/api/v1/account/appearance`). */
export type FinoraTheme = "GLACIER" | "RETRO_ARCADE"; // RETRO_ARCADE is shown to users as "RetroPop"
export type AppearanceMode = "LIGHT" | "DARK" | "SYSTEM";
export type GlassIntensity = "OFF" | "SUBTLE" | "BALANCED" | "IMMERSIVE";
export type GlacierBackground =
  | "THEME_DEFAULT"
  | "GLACIER_FLOW"
  | "OCEAN_MIST"
  | "MIDNIGHT_WAVES"
  | "CRYSTAL_BLOOM"
  | "MINIMAL_FROST"
  | "SOLID";
export type RetroBackground =
  | "THEME_DEFAULT"
  | "RETRO_CLASSIC"
  | "BLUE_SKY"
  | "COMIC_PAPER"
  | "RETRO_MIDNIGHT"
  | "MINIMAL_POP"
  | "SOLID";
export type IllustrationMode = "FULL" | "MINIMAL" | "NONE";
export type Toggle3 = "ON" | "OFF" | "SYSTEM";
export type MotionPreference = "STANDARD" | "REDUCED" | "SYSTEM";
export type SidebarMode = "EXPANDED" | "COLLAPSED" | "REMEMBER";
export type Density = "COMFORTABLE" | "COMPACT";

export interface AppearanceSettings {
  theme: FinoraTheme;
  appearance_mode: AppearanceMode;
  glass_intensity: GlassIntensity;
  backgrounds: { GLACIER: GlacierBackground; RETRO_ARCADE: RetroBackground };
  illustration_mode: IllustrationMode;
  background_animation: Toggle3;
  motion_preference: MotionPreference;
  interface_density: Density;
  sidebar_mode: SidebarMode;
  sidebar_collapsed: boolean;
  hide_balances_by_default: boolean;
  version?: number;
}

export type AppearancePatch = Partial<Omit<AppearanceSettings, "backgrounds" | "version">> & {
  backgrounds?: Partial<AppearanceSettings["backgrounds"]>;
};
