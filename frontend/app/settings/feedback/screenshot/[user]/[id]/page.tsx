import { FeedbackScreenshotView } from "@/components/settings/FeedbackScreenshotView";
import { PageHeader } from "@/components/ui/PageHeader";
import { serverT, titleMeta } from "@/lib/i18n/server";
import "@/components/auth/auth.css";
import "../../../../settings.css";

export const generateMetadata = () => titleMeta((t) => t.feedback.viewWords["feedback.view.title"]);

/** The admin's screenshot page (ADR 0032 section 9): the link in a feedback issue opens here. Admin only (the API says so). */
export default async function Page({ params }: { params: Promise<{ user: string; id: string }> }) {
  const [{ user, id }, t] = await Promise.all([params, serverT()]);
  return (
    <>
      <PageHeader title={t.feedback.viewWords["feedback.view.title"]} back={{ href: "/settings", label: t.common.nav.settings }} />
      <main className="ui-main st-main">
        <FeedbackScreenshotView userId={user} id={id} />
      </main>
    </>
  );
}
