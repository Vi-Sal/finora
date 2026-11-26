import { create } from "zustand";
import type { Theme } from "../types";
type State = {
  theme: Theme;
  privacy: boolean;
  toast: string;
  setTheme: (v: Theme) => void;
  setPrivacy: (v: boolean) => void;
  notify: (v: string) => void;
};
let timer: ReturnType<typeof setTimeout>;
export const useUI = create<State>((set) => ({
  theme: (localStorage.getItem("finora-theme") || "system") as Theme,
  privacy: false,
  toast: "",
  setTheme: (theme) => {
    localStorage.setItem("finora-theme", theme);
    document.documentElement.dataset.theme =
      theme === "system"
        ? matchMedia("(prefers-color-scheme: dark)").matches
          ? "dark"
          : "light"
        : theme;
    set({ theme });
  },
  setPrivacy: (privacy) => set({ privacy }),
  notify: (toast) => {
    clearTimeout(timer);
    set({ toast });
    timer = setTimeout(() => set({ toast: "" }), 4200);
  },
}));
