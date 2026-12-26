import { DevicesSettings } from "@/components/settings/DevicesSettings";
import { PageHeader } from "@/components/ui/PageHeader";
import { serverT, titleMeta } from "@/lib/i18n/server";
import "../settings.css";

export const generateMetadata = () => titleMeta((t) => t.devices.title);

/** Instellingen > Account > Apparaten (ADR 0049 section 3.6). Only with login on; the component draws nothing otherwise. */
export default async function Page() {
  const t = await serverT();
  return (
    <>
      <PageHeader title={t.devices.title} back={{ href: "/settings", label: t.common.nav.settings }} />
      <main className="ui-main st-main">
        <DevicesSettings />
      </main>
    </>
  );
}
