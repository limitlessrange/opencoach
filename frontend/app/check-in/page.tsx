import { CheckInView } from "@/components/home/CheckInView";
import { titleMeta } from "@/lib/i18n/server";

export const generateMetadata = () => titleMeta((t) => t.home.pageTitle.checkIn);

export default function CheckInPage() {
  return <CheckInView />;
}
