import { tr } from "../../i18n/core";
import { useState, type ReactNode } from "react";
import { Link, useLocation } from "react-router-dom";
import { ArrowLeft, Check, CloudOff, Cloud, RotateCcw, Sparkles } from "lucide-react";
import { Card } from "../../components/glass/System";
import { Mascot } from "../../components/theme/Illustrations";
import { useAppearance, resolvedMode } from "../../themes/appearance";
import { BACKGROUNDS, THEMES, resolvedBackground, type ThemeInfo } from "../../themes/theme.registry";
import type { AppearanceSettings, FinoraTheme } from "../../themes/theme.types";
import { useUI } from "../../stores/ui";

/** Accessible single-choice segmented control. */
function Choice<T extends string>({
  label,
  value,
  options,
  onChange,
  disabled,
}: {
  label: string;
  value: T;
  options: [T, string][];
  onChange: (v: T) => void;
  disabled?: boolean;
}) {
  return (
    <div className="studio-row">
      <span className="studio-label" id={"lbl-" + label.replaceAll(" ", "-")}>
        {label}
      </span>
      <div className="segments" role="radiogroup" aria-labelledby={"lbl-" + label.replaceAll(" ", "-")}>
        {options.map(([v, name]) => (
          <button
            key={v}
            type="button"
            role="radio"
            aria-checked={value === v}
            className={value === v ? "active" : ""}
            disabled={disabled}
            onClick={() => onChange(v)}
          >
            {tr(name)}
          </button>
        ))}
      </div>
    </div>
  );
}

/** Miniature dashboard drawn with the theme's own palette (sample values, never account data). */
export function ThemePreview({ theme, mode }: { theme: ThemeInfo; mode: "light" | "dark" }) {
  return (
    <div className={`theme-preview tp-${theme.attr} tp-${mode}`} aria-hidden="true">
      <div className="tp-side">
        <i />
        <i className="on" />
        <i />
        <i />
      </div>
      <div className="tp-main">
        <div className="tp-hero">
          <span>{tr("Total balance")}</span>
          <b>$12,540</b>
        </div>
        <div className="tp-row">
          <div className="tp-card income">
            <span>{tr("Income")}</span>
            <b>$4,200</b>
          </div>
          <div className="tp-card expense">
            <span>{tr("Expenses")}</span>
            <b>$2,860</b>
          </div>
        </div>
        <div className="tp-bars">
          {[40, 62, 48, 78, 58, 88].map((h, i) => (
            <i key={i} style={{ height: h + "%" }} />
          ))}
        </div>
      </div>
      {theme.id === "RETRO_ARCADE" && <Mascot name="wallet" size={58} className="tp-mascot" />}
    </div>
  );
}

function Section({ title, hint, children }: { title: string; hint?: ReactNode; children: ReactNode }) {
  return (
    <Card className="studio-section">
      <div className="card-head">
        <div>
          <h2>{title}</h2>
          {hint && <p>{hint}</p>}
        </div>
      </div>
      {children}
    </Card>
  );
}

export default function AppearanceStudio() {
  const { settings, update, reset, remote, pending } = useAppearance();
  const { pathname } = useLocation();
  const [confirmReset, setConfirmReset] = useState(false);
  const mode = resolvedMode(settings);
  const back = pathname.startsWith("/admin") ? "/admin/settings" : "/settings";
  const set = (patch: Parameters<typeof update>[0]) => void update(patch);
  const current = THEMES.find((t) => t.id === settings.theme) || THEMES[0];
  const bg = resolvedBackground(settings);

  return (
    <div className="appearance-studio">
      <Link to={back} className="back-link">
        <ArrowLeft size={14} /> {tr("Settings")}
      </Link>
      <div className="page-head">
        <div>
          <p className="eyebrow">{tr("APPEARANCE STUDIO")}</p>
          <h1>{tr("Make Finora Yours")}</h1>
          <p>{tr("Personalize your financial experience.")}</p>
        </div>
        <p className="studio-status" role="status" aria-live="polite">
          {pending > 0 ? (
            <>
              <Cloud size={15} /> {tr("Saving…")}
            </>
          ) : remote ? (
            <>
              <Check size={15} /> {tr("Saved to your account on every device")}
            </>
          ) : (
            <>
              <CloudOff size={15} /> {tr("Saved on this device")}
            </>
          )}
        </p>
      </div>

      <Section title={tr("Theme")} hint={tr("Two complete visual identities. Your money, your style.")}>
        <div className="theme-options" role="radiogroup" aria-label={tr("Theme")}>
          {THEMES.map((t) => {
            const on = t.id === settings.theme;
            return (
              <button
                type="button"
                role="radio"
                aria-checked={on}
                key={t.id}
                className={"theme-option" + (on ? " selected" : "")}
                onClick={() => set({ theme: t.id as FinoraTheme })}
              >
                <span className="theme-previews">
                  <ThemePreview theme={t} mode="light" />
                  <ThemePreview theme={t} mode="dark" />
                </span>
                <span className="theme-meta">
                  <strong>
                    {t.name}
                    {on && (
                      <span className="selected-badge">
                        <Check size={13} /> {tr("Selected")}
                      </span>
                    )}
                  </strong>
                  <small>{tr(t.description)}</small>
                  <span className="swatches">
                    {t.palette[mode].map((c) => (
                      <i key={c} style={{ background: c }} title={c} />
                    ))}
                  </span>
                </span>
              </button>
            );
          })}
        </div>
        <Choice
          label={tr("Appearance")}
          value={settings.appearance_mode}
          options={[
            ["LIGHT", "Light"],
            ["DARK", "Dark"],
            ["SYSTEM", "System"],
          ]}
          onChange={(v) => set({ appearance_mode: v })}
        />
      </Section>

      <Section
        title={tr("Background")}
        hint={`${tr("Wallpapers for")} ${current.name}. ${tr("Each theme remembers its own choice.")}`}
      >
        <div className="wallpapers" role="radiogroup" aria-label={tr("Background")}>
          {BACKGROUNDS[settings.theme].map((b) => {
            const on = b.id === bg;
            return (
              <button
                type="button"
                role="radio"
                aria-checked={on}
                key={b.id}
                className={"wallpaper" + (on ? " selected" : "")}
                onClick={() => set({ backgrounds: { [settings.theme]: b.id } as Partial<AppearanceSettings["backgrounds"]> })}
              >
                <span className="wallpaper-art" style={{ background: b.preview[mode] }} aria-hidden="true" />
                <strong>
                  {tr(b.name)} {on && <Check size={14} />}
                </strong>
                <small>{tr(b.description)}</small>
              </button>
            );
          })}
        </div>
      </Section>

      <Section
        title={tr("Glass intensity")}
        hint={
          current.glass
            ? tr("How much of the wallpaper shows through. Tables and forms always stay readable.")
            : tr("RetroPop uses solid retro surfaces, so glass settings don't apply.")
        }
      >
        <Choice
          label={tr("Glass")}
          value={settings.glass_intensity}
          disabled={!current.glass}
          options={[
            ["OFF", "Off"],
            ["SUBTLE", "Subtle"],
            ["BALANCED", "Balanced"],
            ["IMMERSIVE", "Immersive"],
          ]}
          onChange={(v) => set({ glass_intensity: v })}
        />
      </Section>

      <Section title={tr("Illustrations and motion")}>
        <Choice
          label={tr("Decorative illustrations")}
          value={settings.illustration_mode}
          options={[
            ["FULL", "Full"],
            ["MINIMAL", "Minimal"],
            ["NONE", "None"],
          ]}
          onChange={(v) => set({ illustration_mode: v })}
        />
        <p className="studio-note">
          <Sparkles size={14} /> {tr("RetroPop shows Wallet Buddy, Penny, Budget Buddy and Healthy Heart. Minimal keeps them only in empty states.")}
        </p>
        <Choice
          label={tr("Background animation")}
          value={settings.background_animation}
          options={[
            ["ON", "On"],
            ["OFF", "Off"],
            ["SYSTEM", "Follow system"],
          ]}
          onChange={(v) => set({ background_animation: v })}
        />
        <Choice
          label={tr("Motion")}
          value={settings.motion_preference}
          options={[
            ["STANDARD", "Standard"],
            ["REDUCED", "Reduced"],
            ["SYSTEM", "Follow system"],
          ]}
          onChange={(v) => set({ motion_preference: v })}
        />
      </Section>

      <Section title={tr("Layout")}>
        <Choice
          label={tr("Interface density")}
          value={settings.interface_density}
          options={[
            ["COMFORTABLE", "Comfortable"],
            ["COMPACT", "Compact"],
          ]}
          onChange={(v) => set({ interface_density: v })}
        />
        <Choice
          label={tr("Sidebar")}
          value={settings.sidebar_mode}
          options={[
            ["EXPANDED", "Expanded"],
            ["COLLAPSED", "Collapsed"],
            ["REMEMBER", "Remember last state"],
          ]}
          onChange={(v) => set({ sidebar_mode: v })}
        />
      </Section>

      <Section
        title={tr("Financial privacy")}
        hint={tr("Hides amounts on screen. It's a visual display setting, not encryption or an access control.")}
      >
        <label className="setting-line">
          {tr("Hide balances by default")}
          <input
            type="checkbox"
            checked={settings.hide_balances_by_default}
            onChange={(e) => {
              set({ hide_balances_by_default: e.target.checked });
              useUI.getState().setPrivacy(e.target.checked);
            }}
          />
        </label>
      </Section>

      <Card className="studio-section studio-reset">
        <div>
          <h2>{tr("Reset appearance")}</h2>
          <p>{tr("Restores the Glacier defaults. Your financial data and other settings are not touched.")}</p>
        </div>
        {confirmReset ? (
          <div className="actions">
            <button type="button" onClick={() => setConfirmReset(false)}>
              {tr("Cancel")}
            </button>
            <button
              type="button"
              className="primary"
              onClick={() => {
                setConfirmReset(false);
                void reset();
                useUI.getState().setPrivacy(false);
                useUI.getState().notify("Appearance reset");
              }}
            >
              {tr("Reset appearance")}
            </button>
          </div>
        ) : (
          <button type="button" onClick={() => setConfirmReset(true)}>
            <RotateCcw size={15} /> {tr("Reset…")}
          </button>
        )}
      </Card>
    </div>
  );
}
