import { AllNumbersView } from "@/components/status/AllNumbersView";
import { titleMeta } from "@/lib/i18n/server";

export const generateMetadata = () => titleMeta((t) => t.status.cijfers.title);

export default function AllNumbersPage() {
  return <AllNumbersView />;
}
