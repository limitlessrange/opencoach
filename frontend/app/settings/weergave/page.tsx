import { DisplaySettings } from "@/components/settings/DisplaySettings";
import { PageHeader } from "@/components/ui/PageHeader";
import { serverT, titleMeta } from "@/lib/i18n/server";
import "@/components/auth/auth.css";
import "../settings.css";

export const generateMetadata = () => titleMeta((t) => t.energy.words["display.title"]);

/** Instellingen > Weergave (ADR 0034 section 1): large text and the start screen. */
export default async function Page() {
  const t = await serverT();
  return (
    <>
      <PageHeader title={t.energy.words["display.title"]} back={{ href: "/settings", label: t.common.nav.settings }} />
      <main className="ui-main st-main">
        <DisplaySettings />
      </main>
    </>
  );
}
