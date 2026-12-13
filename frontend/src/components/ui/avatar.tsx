import { useState } from "react";

/** First letters of up to two words, e.g. "Dara Sok" → "DS". */
export const initialsOf = (name: unknown) =>
  String(name || "?")
    .split(/\s+/)
    .map((p) => [...p][0] || "")
    .slice(0, 2)
    .join("")
    .toUpperCase();

/** The signed-in account's own photo (copied from Telegram), or null. */
export const ownAvatarUrl = (version: unknown) =>
  version == null ? null : `/api/v1/account/avatar?v=${encodeURIComponent(String(version))}`;

/** A user's photo as seen by the administrator, or null. */
export const userAvatarUrl = (id: unknown, version: unknown) =>
  version == null || id == null
    ? null
    : `/api/v1/admin/users/${encodeURIComponent(String(id))}/avatar?v=${encodeURIComponent(String(version))}`;

/**
 * Round profile picture. Shows the Telegram photo when there is one and falls back to initials
 * when there is none or it fails to load.
 */
export function Avatar({
  name,
  src,
  className = "",
  text,
}: {
  name: unknown;
  src?: string | null;
  className?: string;
  /** Fallback text; defaults to the initials of `name`. */
  text?: string;
}) {
  const [failed, setFailed] = useState<string | null>(null);
  const show = src && failed !== src;
  return (
    <span className={`avatar${show ? " has-photo" : ""}${className ? " " + className : ""}`} aria-hidden="true">
      {show ? (
        <img src={src} alt="" loading="lazy" decoding="async" draggable={false} onError={() => setFailed(src)} />
      ) : (
        (text ?? initialsOf(name))
      )}
    </span>
  );
}
