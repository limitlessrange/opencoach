import { SecuritySettings } from "@/components/settings/SecuritySettings";
import { PageHeader } from "@/components/ui/PageHeader";
import { serverT, titleMeta } from "@/lib/i18n/server";
import "@/components/auth/auth.css";
import "../settings.css";

export const generateMetadata = () => titleMeta((t) => t.admin.security.title);

/** Instellingen > Beheer > Veiligheid (ADR 0046 section 1.5): admins only; the server answers 403 to anyone else. */
export default async function Page() {
  const t = await serverT();
  return (
    <>
      <PageHeader title={t.admin.security.title} back={{ href: "/settings", label: t.common.nav.settings }} />
      <main className="ui-main st-main">
        <SecuritySettings />
      </main>
    </>
  );
}
