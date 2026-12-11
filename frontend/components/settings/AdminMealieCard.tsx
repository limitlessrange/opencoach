"use client";

import { useState } from "react";
import { Section } from "@/components/ui/Section";
import { useAdmin } from "@/components/week/useAdmin";
import { useW } from "@/components/week/useW";
import { MealieServerForm } from "./MealieServerForm";

/**
 * ADR 0028 section 5 (Settings > Beheer): the admin's server-wide Mealie address. Nothing is asked or drawn for anyone
 * but an admin. The title is the app's `setup.step.MEALIE_SERVER`; the form is the one the first-time setup embeds.
 */
export function AdminMealieCard() {
  const admin = useAdmin();
  const { w } = useW();
  const [saved, setSaved] = useState(false);
  if (!admin) return null;
  return (
    <Section title={w("setup.step.MEALIE_SERVER")} className="st-admin-mealie">
      <MealieServerForm loadErrorLine onAttempt={() => setSaved(false)} onSaved={() => setSaved(true)} />
      {saved && (
        <p className="cs-hint" role="status">
          {w("profile.saved")}
        </p>
      )}
    </Section>
  );
}
