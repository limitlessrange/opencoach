import { BodyForm } from "@/components/nogarmin/BodyForm";
import { titleMeta } from "@/lib/i18n/server";

export const generateMetadata = () => titleMeta((t) => t.nogarmin.words["nog.body.title"]);

export default function BodyPage() {
  return <BodyForm />;
}
