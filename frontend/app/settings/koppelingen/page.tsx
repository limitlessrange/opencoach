import { LinksSettings } from "@/components/settings/LinksSettings";
import { PageHeader } from "@/components/ui/PageHeader";
import { serverT, titleMeta } from "@/lib/i18n/server";
import "@/components/auth/auth.css";
import "../settings.css";

export const generateMetadata = () => titleMeta((t) => t.week.words["settings.links"]);

export default async function Page() {
  const t = await serverT();
  return (
    <>
      <PageHeader title={t.week.words["settings.links"]} back={{ href: "/settings", label: t.common.nav.settings }} />
      <main className="ui-main st-main">
        <LinksSettings />
      </main>
    </>
  );
}
