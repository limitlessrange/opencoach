import { Suspense } from "react";
import { JournalView } from "@/components/journal/JournalView";
import { VerloopSegments } from "@/components/ui/VerloopSegments";
import { serverT, titleMeta } from "@/lib/i18n/server";

export const generateMetadata = () => titleMeta((t) => t.journal.pageTitle);

export default async function JournalPage() {
  const t = await serverT();
  return (
    // useSearchParams (?day=yesterday) needs a Suspense boundary so the shell can be prerendered. The fallback holds the
    // same segment bar as the page, so nothing jumps when it lands.
    <Suspense
      fallback={
        <>
          <VerloopSegments current="journal" title={t.journal.pageTitle} />
          <main className="ui-main" data-state="loading" />
        </>
      }
    >
      <JournalView />
    </Suspense>
  );
}
