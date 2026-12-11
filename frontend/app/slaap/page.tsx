import { DomainView } from "@/components/status/DomainView";
import { titleMeta } from "@/lib/i18n/server";

export const generateMetadata = () => titleMeta((t) => t.status.domain.SLEEP_STRESS);

export default function SleepPage() {
  return <DomainView domain="SLEEP_STRESS" />;
}
