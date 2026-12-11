import { VerloopView } from "@/components/status/VerloopView";
import { titleMeta } from "@/lib/i18n/server";

export const generateMetadata = () => titleMeta((t) => t.status.verloop.title);

export default function VerloopPage() {
  return <VerloopView />;
}
