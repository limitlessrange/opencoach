import { NotificationSettings } from "@/components/notify/NotificationSettings";
import { PageHeader } from "@/components/ui/PageHeader";
import { serverT, titleMeta } from "@/lib/i18n/server";
import "@/components/auth/auth.css";
import "../settings.css";

export const generateMetadata = () => titleMeta((t) => t.notify["notify.title"]);

/** Instellingen > Meldingen (ADR 0031, D79): the status line, this device, the devices, the types, quiet hours, the cap. */
export default async function Page() {
  const t = await serverT();
  return (
    <>
      <PageHeader title={t.notify["notify.title"]} back={{ href: "/settings", label: t.common.nav.settings }} />
      <main className="ui-main st-main">
        <NotificationSettings />
      </main>
    </>
  );
}
