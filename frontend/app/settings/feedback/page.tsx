import { FeedbackForm } from "@/components/settings/FeedbackForm";
import { PageHeader } from "@/components/ui/PageHeader";
import { serverT, titleMeta } from "@/lib/i18n/server";
import "@/components/auth/auth.css";
import "../settings.css";

export const generateMetadata = () => titleMeta((t) => t.feedback.words["feedback.title"]);

/** Instellingen > Feedback geven (ADR 0032, D88). */
export default async function Page() {
  const t = await serverT();
  return (
    <>
      <PageHeader title={t.feedback.words["feedback.title"]} back={{ href: "/settings", label: t.common.nav.settings }} />
      <main className="ui-main st-main">
        <FeedbackForm />
      </main>
    </>
  );
}
