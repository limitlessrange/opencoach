import { InsightsView } from "@/components/insights/InsightsView";
import { titleMeta } from "@/lib/i18n/server";

export const generateMetadata = () => titleMeta((t) => t.insights.pageTitle);

export default function InsightsPage() {
  return <InsightsView />;
}
