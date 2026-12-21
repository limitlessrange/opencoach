import { StrengthView } from "@/components/strength/StrengthView";
import { titleMeta } from "@/lib/i18n/server";

export const generateMetadata = () => titleMeta((t) => t.strength.pageTitle);

export default function StrengthPage() {
  return <StrengthView />;
}
