import { ExportSettings } from "@/components/settings/ExportSettings";
import { PageHeader } from "@/components/ui/PageHeader";
import { serverT, titleMeta } from "@/lib/i18n/server";
import "@/components/auth/auth.css";
import "../settings.css";

export const generateMetadata = () => titleMeta((t) => t.account.export.title);

/** Instellingen > Gegevens > Je gegevens downloaden (ADR 0049 section 1.4). */
export default async function Page() {
  const t = await serverT();
  return (
    <>
      <PageHeader title={t.account.export.title} back={{ href: "/settings", label: t.common.nav.settings }} />
      <main className="ui-main st-main">
        <ExportSettings />
      </main>
    </>
  );
}
