import i18n from "i18next";
import { initReactI18next } from "react-i18next";
import km from "./km.json";

export type Language = "en" | "km";
const cache = "finora-language";
function readLanguage(): Language {
  try { return localStorage.getItem(cache) === "km" ? "km" : "en"; }
  catch { return "en"; }
}
const initial = readLanguage();
void i18n.use(initReactI18next).init({
  lng: initial, fallbackLng: "en", supportedLngs: ["en","km"],
  resources: { en: { translation: {} }, km: { translation: km } },
  keySeparator: false, nsSeparator: false, interpolation: { escapeValue: false },
});
document.documentElement.lang = initial;

export function setLanguage(language: Language) {
  document.documentElement.lang = language;
  try { localStorage.setItem(cache, language); } catch { /* private browsing */ }
  if (i18n.language !== language) void i18n.changeLanguage(language);
}

// English source phrases are keys. Only pass application copy, never user data.
const keys = new Map(Object.keys(km).map(key => [key.toLowerCase(),key]));
export function tr(text: string): string {
  if (i18n.language !== "km" || !text) return text;
  const key = Object.hasOwn(km, text) ? text : keys.get(text.toLowerCase().replaceAll("_", " "));
  return key ? i18n.t(key) : text;
}
export const locale = () => i18n.language === "km" ? "km-KH" : "en-GB";

export function categoryName(name: string, builtin: unknown) {
  return builtin === true ? tr(name) : name;
}

export function insight(body: string) {
  if (locale() !== "km-KH") return body;
  return tr(body)
    .replace(/^Expenses are (.+) higher than the previous period\.$/, "ចំណាយកើនឡើង $1 ធៀបនឹងគ្រាមុន។")
    .replace(/^Expenses are (.+) lower than the previous period\.$/, "ចំណាយថយចុះ $1 ធៀបនឹងគ្រាមុន។")
    .replace(/^Your net saving rate rose by (.+) percentage points to (.+)\.$/, "អត្រាសន្សំសុទ្ធកើនឡើង $1 ពិន្ទុភាគរយ ដល់ $2។")
    .replace(/ accounts for the most spending in this period\.$/, " ជាប្រភេទចំណាយច្រើនបំផុតក្នុងគ្រានេះ។")
    .replace(/ represents ([\d.]+%) of spending in this period\.$/, " ស្មើនឹង $1 នៃចំណាយក្នុងគ្រានេះ។")
    .replace(/ has used ([\d.]+%) of its limit\.$/, " បានប្រើ $1 នៃដែនកំណត់។")
    .replace(/ reached its target date before the target amount\.$/, " បានដល់ថ្ងៃគោលដៅមុនសម្រេចចំនួនប្រាក់។")
    .replace(/ needs more than its planned contribution to finish on time\.$/, " ត្រូវការប្រាក់សន្សំលើសផែនការដើម្បីសម្រេចទាន់ពេល។");
}

export function localMessage(text: string) {
  if (locale() !== "km-KH") return text;
  return tr(text)
    .replace(/^That code is incorrect\. (\d+) attempts? left\.$/, "កូដមិនត្រឹមត្រូវ។ អាចព្យាយាមបាន $1 ដងទៀត។")
    .replace(/^Please wait (\d+) seconds before requesting another code\.$/, "សូមរង់ចាំ $1 វិនាទី មុនស្នើកូដថ្មី។")
    .replace(/^Overdue since /, "ហួសកំណត់តាំងពី ")
    .replace(/^Scheduled for /, "បានកំណត់សម្រាប់ ");
}
