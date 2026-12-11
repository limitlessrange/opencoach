import { WeekView } from "@/components/status/WeekView";
import { titleMeta } from "@/lib/i18n/server";

export const generateMetadata = () => titleMeta((t) => t.status.week.title);

export default function WeekPage() {
  return <WeekView />;
}
