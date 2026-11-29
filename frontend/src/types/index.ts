export type Currency = "USD" | "KHR";
export type Theme = "system" | "light" | "dark";
export type Datum = Record<string, string | number | boolean | null>;
export interface Profile {
  id: string;
  full_name: string;
  email: string;
  picture: string | null;
  username?: string | null;
  must_change_password?: boolean;
  auth_method?: "google" | "password";
}
export interface Preferences {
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
