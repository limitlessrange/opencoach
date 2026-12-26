import { SecondStepSettings } from "@/components/settings/SecondStepSettings";
import { PageHeader } from "@/components/ui/PageHeader";
import { serverT, titleMeta } from "@/lib/i18n/server";
import "../settings.css";

// The title is the page's name only: never a key, a code or a state (ADR 0049 section 3.6).
export const generateMetadata = () => titleMeta((t) => t.second.title);

/** Instellingen > Account > Tweede stap (ADR 0049 section 3.6). Only with login on; the component draws nothing otherwise. */
export default async function Page() {
  const t = await serverT();
  return (
    <>
      <PageHeader title={t.second.title} back={{ href: "/settings", label: t.common.nav.settings }} />
      <main className="ui-main st-main">
        <SecondStepSettings />
      </main>
    </>
  );
}
