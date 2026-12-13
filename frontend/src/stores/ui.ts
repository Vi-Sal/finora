import { create } from "zustand";
import { readCache } from "../themes/appearance";
type State = {
  /** Display-only privacy mode (not encryption, not an authorization boundary). */
  privacy: boolean;
  toast: string;
  setPrivacy: (v: boolean) => void;
  notify: (v: string) => void;
};
let timer: ReturnType<typeof setTimeout>;
export const useUI = create<State>((set) => ({
  // Start hidden when the account hides balances by default, so amounts never flash at startup.
  privacy: readCache().hide_balances_by_default,
  toast: "",
  setPrivacy: (privacy) => {
    document.documentElement.dataset.privacy = String(privacy);
    set({ privacy });
  },
  notify: (toast) => {
    clearTimeout(timer);
    set({ toast });
    timer = setTimeout(() => set({ toast: "" }), 4200);
  },
}));
