export type Currency = "USD" | "KHR";
export type Theme = "system" | "light" | "dark";
export type Datum = Record<string, string | number | boolean | null>;
export interface Profile {
  id: string;
  full_name: string;
  picture: string | null;
  username?: string | null;
  must_change_password?: boolean;
  migration_required?: boolean;
  auth_method?: "password";
  has_phone?: boolean;
  phone_masked?: string | null;
  phone_source?: string | null;
  telegram_username?: string | null;
  telegram_linked_at?: string | null;
  telegram_verified_at?: string | null;
  /** Finora 1.8 RBAC (from /auth/me). */
  role?: "USER" | "ADMIN" | null;
  status?: string;
  permissions?: string[];
  menus?: MenuItem[];
  default_route?: string;
  telegram_connected?: boolean;
  /** Finora 1.10: set when a Telegram profile photo is stored; changes when it changes. */
  avatar_version?: number | null;
  use_telegram_photo?: boolean;
  /** Finora 2.0 appearance (see themes/theme.types.ts). */
  appearance?: import("../themes/theme.types").AppearanceSettings;
}
export interface MenuItem {
  code: string;
  label: string;
  label_key?: string | null;
  icon: string;
  path: string;
  group: string;
  order: number;
  children?: MenuItem[];
}
export interface Preferences {
  language?: "en" | "km";
  currency: Currency;
  theme: Theme;
  privacy: boolean;
  timezone: string;
  onboarded: boolean;
  default_wallet: string | null;
  reduced_motion: boolean;
  week_start: number;
  cycle_start: number;
  dashboard_layout: string;
  safety_buffer: string;
  notifications_enabled: boolean;
}
export interface Page {
  items: Datum[];
  total: number;
  page: number;
  size: number;
}
export interface Summary {
  balance: string | null;
  income: string | null;
  expenses: string | null;
  net: string | null;
  savings: string | null;
  savings_rate: string | null;
  allocation_rate: string | null;
  available: string | null;
  reserved: string | null;
  safe_to_spend: string | null;
  obligations: string | null;
  buffer: string | null;
  planned: string | null;
  daily: string | null;
  budget_remaining: string | null;
  changes?: Record<string, string | null>;
  previous: Partial<Summary>;
  currency: Currency;
  from: string;
  to: string;
}
