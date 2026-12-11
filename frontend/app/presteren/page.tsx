import { DomainView } from "@/components/status/DomainView";
import { titleMeta } from "@/lib/i18n/server";

export const generateMetadata = () => titleMeta((t) => t.status.domain.PERFORMING);

export default function PerformingPage() {
  return <DomainView domain="PERFORMING" />;
}
