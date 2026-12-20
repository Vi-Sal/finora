import { useEffect, useState } from "react";
import { useTranslation } from "react-i18next";
import { useQueryClient } from "@tanstack/react-query";
import { ChevronDown } from "lucide-react";
import { api } from "../services/api";
import { useUI } from "../stores/ui";
import type { Preferences } from "../types";
import { setLanguage, tr, type Language } from "./core";

export function LanguagePicker({ account = false }: { account?: boolean }) {
  const { i18n } = useTranslation();
  const client = useQueryClient();
  const [saving, setSaving] = useState(false);
  const current = i18n.language === "km" ? "km" : "en";
  async function choose(language: Language) {
    setLanguage(language);
    if (!account) return;
    setSaving(true);
    try {
      await api("/account/language", "PATCH", { language });
      await client.cancelQueries({queryKey:["/preferences"]});
      client.setQueryData<Preferences>(["/preferences"], old => old && {...old,language});
    } catch {
      setLanguage(current);
      useUI.getState().notify(tr("Could not save language. Please try again."));
    } finally { setSaving(false); }
  }
  return (
    <label className="language-picker">
      <span aria-hidden="true">{current === "km" ? "🇰🇭" : "🇺🇸"}</span>
      <span aria-hidden="true">{current === "km" ? "ភាសាខ្មែរ" : "English"}</span>
      <ChevronDown size={14} aria-hidden="true" />
      <select aria-label={tr("Language")} value={current} disabled={saving}
        onChange={e => void choose(e.target.value === "km" ? "km" : "en")}>
        <option value="en" lang="en">🇺🇸 English</option>
        <option value="km" lang="km">🇰🇭 ភាសាខ្មែរ</option>
      </select>
    </label>
  );
}

export function useAccountLanguage(language?: Language) {
  useEffect(() => { if (language) setLanguage(language); }, [language]);
}
