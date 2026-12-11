import { Suspense } from "react";
import { WeekView } from "@/components/week/WeekView";
import { serverT, titleMeta } from "@/lib/i18n/server";

export const generateMetadata = () => titleMeta((t) => t.week.words["nav.week"]);

export default async function WeekPage() {
  const t = await serverT();
  return (
    // useSearchParams (?week=) needs a Suspense boundary so the shell can be prerendered.
    <Suspense fallback={<main className="wk-page" data-state="loading" aria-busy="true"><p className="wk-eyebrow">{t.week.words["week.title"]}</p></main>}>
      <WeekView />
    </Suspense>
  );
}
