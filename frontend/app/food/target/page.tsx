import { TargetView } from "@/components/food/TargetView";
import { titleMeta } from "@/lib/i18n/server";

export const generateMetadata = () => titleMeta((t) => t.food.words["target.title"]);

export default function TargetPage() {
  return <TargetView />;
}
