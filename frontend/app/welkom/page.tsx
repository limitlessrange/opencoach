import { Welkom } from "@/components/onboarding/Welkom";
import { titleMeta } from "@/lib/i18n/server";

export const generateMetadata = () => titleMeta((t) => t.onboarding.words["welcome.title"]);

/** ADR 0033 section 2: the first-login flow. A route of its own, in the 38rem settings column; the server's step wins on load. */
export default function WelkomPage() {
  return <Welkom />;
}
