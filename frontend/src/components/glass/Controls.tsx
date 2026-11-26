import type { ComponentProps, ReactNode } from "react";
import { Button as GlassButton } from "../ui/button";
import { GlassModal } from "../ui/dialog";
export { GlassButton, GlassModal };
export const GlassSheet = GlassModal;
export function GlassPanel(props: ComponentProps<"section">) {
  return (
    <section
      {...props}
      className={["card", props.className].filter(Boolean).join(" ")}
    />
  );
}
export const GlassCard = GlassPanel;
export function GlassSidebar(props: ComponentProps<"aside">) {
  return <aside {...props} className={"sidebar " + (props.className || "")} />;
}
export function GlassNavbar(props: ComponentProps<"header">) {
  return <header {...props} className={"topbar " + (props.className || "")} />;
}
export function GlassTabs(props: ComponentProps<"div">) {
  return <div {...props} className={"segments " + (props.className || "")} />;
}
export function GlassSelect(props: ComponentProps<"select">) {
  return <select {...props} />;
}
export const GlassDropdown = GlassSelect;
export function GlassInput(props: ComponentProps<"input">) {
  return <input {...props} />;
}
export function GlassDatePicker(props: ComponentProps<"input">) {
  return <GlassInput {...props} type="date" />;
}
export function GlassTooltip({
  description,
  children,
}: {
  description: string;
  children: ReactNode;
}) {
  return (
    <span
      title={description}
      aria-label={description}
      tabIndex={0}
      className="tooltip-trigger"
    >
      {children}
      <span role="tooltip">{description}</span>
    </span>
  );
}
export function GlassPopover({
  title,
  children,
}: {
  title: string;
  children: ReactNode;
}) {
  return (
    <details>
      <summary>{title}</summary>
      {children}
    </details>
  );
}
