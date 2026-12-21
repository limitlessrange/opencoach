import { EnergySettings } from "@/components/settings/EnergySettings";
import { PageHeader } from "@/components/ui/PageHeader";
import { serverT, titleMeta } from "@/lib/i18n/server";
import "@/components/auth/auth.css";
import "../settings.css";

export const generateMetadata = () => titleMeta((t) => t.energy.words["fn.energy"]);

/** Instellingen > Energie (ADR 0034 section 8): notification, limit, medication, agreements, wipe. */
export default async function Page() {
  const t = await serverT();
  return (
    <>
      <PageHeader title={t.energy.words["fn.energy"]} back={{ href: "/settings", label: t.common.nav.settings }} />
      <main className="ui-main st-main">
        <EnergySettings />
      </main>
    </>
  );
}
