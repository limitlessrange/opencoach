"use client";

import { useCallback } from "react";
import { CheckInPanel, type SavedResult } from "./CheckInPanel";
import { PageError, PageLoading } from "./PageState";
import { useHome } from "./useHome";
import { useT } from "@/components/i18n/LangProvider";
import type { Journal } from "@/lib/api";
import { PageHeader } from "@/components/ui/PageHeader";
import "./home.css";


/** "Show all" of the morning check-in (system.md section 5): every due spot with the same one-Save panel. */
export function CheckInView() {
  const { home: t } = useT();
  const BACK = { href: "/", label: t.today.title };
  const { state, refreshFailed, reread, patch, retry } = useHome();
  const onSaved = useCallback(
    ({ checkin, body }: SavedResult) => {
      patch({ ...(checkin ? { checkin } : {}), ...(body ? { body } : {}) });
      return reread();
    },
    [patch, reread],
  );

  const onJournal = useCallback(
    (journal: Journal | null) => {
      if (journal) patch({ journal });
      return reread();
    },
    [patch, reread],
  );

  if (state.kind === "loading") return <PageLoading title={t.checkInPage.title} back={BACK} text={t.checkInPage.loading} />;
  if (state.kind === "error") return <PageError title={t.checkInPage.title} back={BACK} error={state.error} onRetry={retry} fallback={t.checkInPage.loadError} />;
  const { home } = state;
  return (
    <>
      <PageHeader title={t.checkInPage.title} back={BACK} />
      {refreshFailed && (
        <div className="hm-notes">
          <p className="ui-sub" role="status">
            {t.today.refreshFailed}
          </p>
        </div>
      )}
      <main className="ui-main" data-state="ready">
        <CheckInPanel className="ui-s8" all followUps={home.body.followUps} tagOptions={home.body.tagOptions} checkin={home.checkin} today={home.date} onSaved={onSaved} journal={home.journal} onJournal={onJournal} />
      </main>
    </>
  );
}
