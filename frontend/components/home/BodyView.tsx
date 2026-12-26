"use client";

import { useCallback } from "react";
import { useRouter, useSearchParams } from "next/navigation";
import { useT } from "@/components/i18n/LangProvider";
import type { Body } from "@/lib/api";
import { PageHeader } from "@/components/ui/PageHeader";
import { VerloopSegments } from "@/components/ui/VerloopSegments";
import { ScopeSwitch } from "@/components/v2/ScopeSwitch";
import { BodyLog } from "./BodyLog";
import { PageError, PageLoading } from "./PageState";
import { useHome } from "./useHome";
import "./home.css";

/**
 * Lichaam (v2 §2, §3; mock `body`): inside Verloop › Dagboek, switched by the `Dagboek | Lichaam` chips. The real
 * BodyMap with ink severity marks, its Marked list and all parts.
 */
export function BodyView() {
  const { common, home: t, status } = useT();
  const { state, reread, patch, retry } = useHome();
  // D81 B17: Vandaag's "Er doet iets pijn" (?from=today) opens this map as the region picker; a saved rating returns to Vandaag.
  const fromToday = useSearchParams().get("from") === "today";
  const router = useRouter();
  const onRated = useCallback(() => {
    if (fromToday) router.push("/");
  }, [fromToday, router]);
  const onChanged = useCallback(
    (body: Body) => {
      patch({ body });
      void reread(); // the call and the patterns change with the body; Today re-reads again on open
    },
    [patch, reread],
  );
  const onStale = useCallback(() => void reread(), [reread]);
  const title = fromToday ? status.spot.new : common.nav.body;

  // Lichaam is Dagboek's second scope (ADR 0024 §4.4): the Verloop bar with Dagboek current, the chips with Lichaam on.
  // From Vandaag it is one task, as the app's page "Er doet iets pijn": that title, the way back, and no other tabs (#210).
  const bar = fromToday ? <PageHeader title={title} back={{ href: "/", label: common.nav.today }} /> : <VerloopSegments current="journal" title={title} />;
  if (state.kind === "loading") return <PageLoading title={title} text={t.bodyView.loading} header={bar} />;
  if (state.kind === "error") return <PageError title={title} error={state.error} onRetry={retry} fallback={t.bodyView.loadError} header={bar} />;
  const { body } = state.home;
  return (
    <>
      {bar}
      <main className="ui-main" data-state="ready">
        {!fromToday && <ScopeSwitch current="body" />}
        <div className="ui-bodywrap ui-panel">
          <BodyLog body={body} onChanged={onChanged} onStale={onStale} onRated={onRated} heading={t.bodyView.mark} headingHidden={fromToday} headingLevel={2} />
        </div>
      </main>
    </>
  );
}
