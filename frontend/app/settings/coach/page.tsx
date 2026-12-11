import { Suspense } from "react";
import { CoachSettings } from "@/components/settings/CoachSettings";
import { PageHeader } from "@/components/ui/PageHeader";
import { serverT, titleMeta } from "@/lib/i18n/server";
import "@/components/auth/auth.css";
import "../settings.css";

export const generateMetadata = () => titleMeta((t) => t.week.words["settings.coach"]);

export default async function Page() {
  const t = await serverT();
  return (
    <>
      <PageHeader title={t.week.words["settings.coach"]} back={{ href: "/settings", label: t.common.nav.settings }} />
      <main className="ui-main st-main">
        {/* useSearchParams (?edit=pace) needs a Suspense boundary so the shell can be prerendered. */}
        <Suspense fallback={null}>
          <CoachSettings />
        </Suspense>
      </main>
    </>
  );
}
