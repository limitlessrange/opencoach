import { Suspense } from "react";
import { BodyView } from "@/components/home/BodyView";
import { VerloopSegments } from "@/components/ui/VerloopSegments";
import { serverT, titleMeta } from "@/lib/i18n/server";

export const generateMetadata = () => titleMeta((t) => t.home.pageTitle.body);

export default async function BodyPage() {
  const t = await serverT();
  return (
    // useSearchParams (?from=today, Vandaag's "Er doet iets pijn") needs a Suspense boundary so the shell can be prerendered.
    <Suspense
      fallback={
        <>
          <VerloopSegments current="journal" title={t.common.nav.body} />
          <main className="ui-main" data-state="loading" />
        </>
      }
    >
      <BodyView />
    </Suspense>
  );
}
