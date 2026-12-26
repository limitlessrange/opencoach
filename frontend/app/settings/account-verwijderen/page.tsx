import { DeleteAccount } from "@/components/settings/DeleteAccount";
import { PageHeader } from "@/components/ui/PageHeader";
import { serverT, titleMeta } from "@/lib/i18n/server";
import "@/components/auth/auth.css";
import "../settings.css";

export const generateMetadata = () => titleMeta((t) => t.account.delete.title);

/** Instellingen > Account > Account verwijderen (ADR 0049 section 1.4). */
export default async function Page() {
  const t = await serverT();
  return (
    <>
      <PageHeader title={t.account.delete.title} back={{ href: "/settings", label: t.common.nav.settings }} />
      <main className="ui-main st-main">
        <DeleteAccount />
      </main>
    </>
  );
}
