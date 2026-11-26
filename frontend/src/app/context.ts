import { createContext, useContext } from "react";
import type { Profile, Preferences, Datum } from "../types";
export const Workspace = createContext<{
  user: Profile;
  prefs: Preferences;
  add: (v?: Datum, date?: string) => void;
} | null>(null);
export const useWorkspace = () => {
  const value = useContext(Workspace);
  if (!value) throw Error("Workspace unavailable");
  return value;
};
