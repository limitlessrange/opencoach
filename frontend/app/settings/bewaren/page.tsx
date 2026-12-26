import { RetentionSettings } from "@/components/settings/RetentionSettings";
import { PageHeader } from "@/components/ui/PageHeader";
import { serverT, titleMeta } from "@/lib/i18n/server";
import "../settings.css";

export const generateMetadata = () => titleMeta((t) => t.keep.title);

/** Instellingen > Gegevens > Hoe lang bewaren (ADR 0049 section 2.6). Drawn with login off too: it is the owner's data. */
export default async function Page() {
  const t = await serverT();
  return (
    <>
      <PageHeader title={t.keep.title} back={{ href: "/settings", label: t.common.nav.settings }} />
      <main className="ui-main st-main">
        <RetentionSettings />
      </main>
    </>
  );
}
