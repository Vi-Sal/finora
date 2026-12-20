import { afterEach, expect, it } from "vitest";
import { categoryName, insight, localMessage, setLanguage, tr } from "./core";
import { money, shortDate, label } from "../utils/format";
import km from "./km.json";

afterEach(() => setLanguage("en"));

it("uses Khmer for UI copy, falls back to English, and restores English", () => {
  setLanguage("km");
  expect(document.documentElement.lang).toBe("km");
  expect(tr("Dashboard")).toBe("ផ្ទាំងគ្រប់គ្រង");
  expect(tr("Unknown future phrase")).toBe("Unknown future phrase");
  expect(label("BANK_ACCOUNT")).toBe("គណនីធនាគារ");
  expect(shortDate("2026-12-20")).toContain("ធ្នូ");
  expect(money("1234.5678")).toBe("$1,234.57");
  setLanguage("en");
  expect(tr("Dashboard")).toBe("Dashboard");
});

it("leaves personal names alone and preserves dynamic quantities", () => {
  setLanguage("km");
  expect(categoryName("Salary", false)).toBe("Salary");
  expect(categoryName("Salary", true)).toBe("ប្រាក់ខែ");
  expect(insight("My budget has used 98.3% of its limit.")).toContain("My budget បានប្រើ 98.3%");
  expect(localMessage("That code is incorrect. 2 attempts left.")).toContain("2 ដង");
});

it("has no empty translations or accidental placeholder values", () => {
  for (const [key, value] of Object.entries(km)) {
    expect(value.trim(), key).not.toBe("");
    expect(value, key).not.toBe("-");
  }
});
