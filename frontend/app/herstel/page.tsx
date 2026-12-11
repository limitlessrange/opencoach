import { DomainView } from "@/components/status/DomainView";
import { titleMeta } from "@/lib/i18n/server";

export const generateMetadata = () => titleMeta((t) => t.status.domain.RECOVERY);

export default function RecoveryPage() {
  return <DomainView domain="RECOVERY" />;
}
