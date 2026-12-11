"use client";

import { useCallback, useState } from "react";
import { useRouter, useSearchParams } from "next/navigation";
import { PageHeader } from "@/components/ui/PageHeader";
import { useW } from "@/components/week/useW";
import { CoachChat } from "./CoachChat";
import "./chat.css";

/**
 * The Coach tab root (ADR 0028 section 1): title and the transcript; a tab root has no back link. `?text=` prefills
 * the composer (ADR 0026: "Vraag de coach om dit aan te passen"); the person still sends it.
 */
export function CoachPage() {
  const { w } = useW();
  const router = useRouter();
  const params = useSearchParams();
  const text = params?.get("text") ?? "";
  // Vandaag's "Vertel het de coach" arrives with ?intent=checkin (ADR 0024 4.3); kept from the first render on
  const [checkin] = useState(() => params?.get("intent") === "checkin");
  // The Vandaag coach note's "Reageer" arrives with ?focus=composer (ADR 0028 section 3)
  const [focus] = useState(() => params?.get("focus") === "composer");
  const dropFocus = useCallback(() => router.replace("/coach"), [router]);
  return (
    <>
      <PageHeader title={w("chat.title")} actions />
      <main className="ui-main ch-main">
        <CoachChat initialText={text.slice(0, 2000)} intent={checkin ? "CHECKIN" : undefined} onIntentSpent={() => router.replace("/coach")} focusComposer={focus} onFocusSpent={dropFocus} />
      </main>
    </>
  );
}
