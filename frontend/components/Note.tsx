import type { ReactNode } from "react";
import { useT } from "@/components/i18n/LangProvider";

export type NoteKind = "ok" | "warn" | "error";
/** Text with a 3 px left rule; the leading word carries the meaning, the rule colour only reinforces it. */
export function Note({
  kind,
  role,
  children,
}: {
  kind: NoteKind;
  role?: "alert" | "status";
  children: ReactNode;
}) {
  const { settings } = useT();
  return (
    <p className={`settingsNote settingsNote-${kind}`} role={role}>
      <strong>{settings.note[kind]}</strong> {children}
    </p>
  );
}
