import { AccountCard } from "@/components/auth/AccountCard";
import { AdminMealieCard } from "@/components/settings/AdminMealieCard";
import { UsersCard } from "@/components/settings/UsersCard";
import { LanguageCard } from "@/components/settings/LanguageCard";
import { AboutGroup, AdminGroup, CoachGroup, DataGroup, DisplayGroup, FeedbackGroup, FunctionsGroup, LinksGroup, NotifyGroup, SecurityRow } from "@/components/settings/SettingsGroups";
import StatusPanel from "@/components/StatusPanel";
import { PageHeader } from "@/components/ui/PageHeader";
import { serverT, titleMeta } from "@/lib/i18n/server";
import "@/components/auth/auth.css";
import "./settings.css";

export const generateMetadata = () => titleMeta((t) => t.common.nav.settings);

/** ADR 0028 item 9, as the app's root: Account · Functies (ADR 0033 D93) · Coach · Meldingen (D79) · Koppelingen · Gegevens · Taal · Beheer (admin) · Feedback (ADR 0032, only when the server has it on) · Over. */
export default async function SettingsPage() {
  const t = await serverT();
  return (
    <>
      <PageHeader title={t.common.nav.settings} back={{ href: "/", label: t.common.nav.today }} backPhoneOnly />
      <main className="ui-main st-main">
        <AccountCard />
        <FunctionsGroup />
        <DisplayGroup />
        <CoachGroup />
        <NotifyGroup />
        <LinksGroup />
        <DataGroup>
          <StatusPanel />
        </DataGroup>
        <LanguageCard />
        <AdminGroup>
          <UsersCard />
          <SecurityRow />
          <AdminMealieCard />
        </AdminGroup>
        <FeedbackGroup />
        <AboutGroup />
      </main>
    </>
  );
}
