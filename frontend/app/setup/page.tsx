import { SetupView } from "@/components/setup/SetupView";
import { titleMeta } from "@/lib/i18n/server";

export const generateMetadata = () => titleMeta((t) => t.week.words["setup.title"]);

export default function SetupPage() {
  return <SetupView />;
}
