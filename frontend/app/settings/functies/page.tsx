import { FunctionsSettings } from "@/components/settings/FunctionsSettings";
import { PageHeader } from "@/components/ui/PageHeader";
import { serverT, titleMeta } from "@/lib/i18n/server";
import "@/components/auth/auth.css";
import "../settings.css";

export const generateMetadata = () => titleMeta((t) => t.onboarding.words["settings.functions"]);

/** Instellingen > Functies (ADR 0033 section 3.5, D93): the three switches, the coach row, the Garmin block. */
export default async function Page() {
  const t = await serverT();
  return (
    <>
      <PageHeader title={t.onboarding.words["settings.functions"]} back={{ href: "/settings", label: t.common.nav.settings }} />
      <main className="ui-main st-main">
        <FunctionsSettings />
      </main>
    </>
  );
}
