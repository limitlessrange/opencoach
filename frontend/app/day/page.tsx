import { Suspense } from "react";
import { AnswerLoading } from "@/components/dashboard/AnswerLoading";
import { DailyDashboard } from "@/components/dashboard/DailyDashboard";
import { PageHeader } from "@/components/ui/PageHeader";
import { serverT, titleMeta } from "@/lib/i18n/server";

export const generateMetadata = () => titleMeta((t) => t.day.pageTitle);

export default async function DayDetails() {
  const t = await serverT();
  return (
    /* useSearchParams needs a Suspense boundary so the shell can be prerendered. The fallback keeps the page's one h1
       and reserves the answer area, so the first read doesn't jump when the dashboard mounts. */
    <Suspense
      fallback={
        <>
          <PageHeader title={t.day.pageTitle} />
          <main className="ui-main day-main">
            <AnswerLoading />
          </main>
        </>
      }
    >
      <DailyDashboard />
    </Suspense>
  );
}
