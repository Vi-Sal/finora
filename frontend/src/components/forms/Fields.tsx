import { categoryName, tr } from "../../i18n/core";
import { GlassSelect, GlassInput } from "../glass/Controls";
import { Button } from "../ui/button";
import { useState } from "react";
import { useForm } from "react-hook-form";
import { useSave } from "../../services/api";
import { GlassModal } from "../ui/dialog";
import { useUI } from "../../stores/ui";
import type { Datum } from "../../types";
export type Option = { value: string; label: string };
export type Field = {
  key: string;
  label: string;
  type?:
    | "number"
    | "date"
    | "select"
    | "text"
    | "checkbox"
    | "color"
    | "textarea";
  options?: Option[];
  required?: boolean;
  step?: string;
  min?: string;
  max?: string;
  value?: string | boolean;
};
export const opts = (values: string[]): Option[] =>
  values.map((value) => ({
    value,
    label: tr(value
      .toLowerCase()
      .replaceAll("_", " ")
      .replace(/^./, (c) => c.toUpperCase())),
  }));
export const choices = (rows: Datum[], key = "name"): Option[] =>
  rows.map((r) => ({ value: String(r.id), label: categoryName(String(r[key]), r.builtin_category) }));
export function Editor({
  title,
  fields,
  path,
  method = "POST",
  initial = {},
  onClose,
  submit = "Save",
  map,
}: {
  title: string;
  fields: Field[];
  path: string;
  method?: string;
  initial?: Datum;
  onClose: () => void;
  submit?: string;
  map?: (v: Record<string, unknown>) => Record<string, unknown>;
}) {
  const save = useSave();
  const [key] = useState(() => crypto.randomUUID());
  const notify = useUI((s) => s.notify);
  const { register, handleSubmit } = useForm<Record<string, unknown>>({
    defaultValues: Object.fromEntries(
      fields.map((f) => [
        f.key,
        initial[f.key] ??
          f.value ??
          (f.type === "checkbox"
            ? false
            : f.type === "select"
              ? f.options?.[0]?.value
              : ""),
      ]),
    ),
  });
  return (
    <GlassModal title={tr(title)} onClose={onClose}>
      <form
        className="form"
        onSubmit={handleSubmit(async (values) => {
          const clean = Object.fromEntries(
            Object.entries(values).map(([k, v]) => [k, v === "" ? null : v]),
          );
          try {
            await save.mutateAsync({
              path,
              method,
              body: map ? map(clean) : clean,
              key,
            });
            notify("Changes saved");
            onClose();
          } catch {
            /* inline feedback below */
          }
        })}
      >
        {fields.map((f) => (
          <label key={f.key} className={f.type === "checkbox" ? "check" : ""}>
            {f.type !== "checkbox" && tr(f.label)}
            {f.type === "select" ? (
              <GlassSelect required={f.required} {...register(f.key)}>
                {f.options?.map((o) => (
                  <option value={o.value} key={o.value}>
                    {o.label}
                  </option>
                ))}
              </GlassSelect>
            ) : f.type === "textarea" ? (
              <textarea {...register(f.key)} />
            ) : (
              <GlassInput
                type={f.type || "text"}
                step={f.step || "any"}
                min={f.min}
                max={f.max}
                maxLength={f.type === "text" || !f.type ? 160 : undefined}
                required={f.required}
                {...register(f.key)}
              />
            )}{" "}
            {f.type === "checkbox" && tr(f.label)}
          </label>
        ))}
        {save.error && (
          <div className="error" role="alert">
            {save.error.message}
          </div>
        )}
        <Button disabled={save.isPending}>
          {tr(save.isPending ? "Saving…" : submit)}
        </Button>
      </form>
    </GlassModal>
  );
}
