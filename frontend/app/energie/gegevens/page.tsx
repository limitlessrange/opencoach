import { EnergyPatternsView } from "@/components/energy/EnergyPatterns";
import { titleMeta } from "@/lib/i18n/server";

export const generateMetadata = () => titleMeta((t) => t.energy.words["energy.patterns.title"]);

/** `/energie/gegevens`: "Wat je ziet in je gegevens" (ADR 0034 section 10): the links in the person's own data, never causes. */
export default function PatternsPage() {
  return <EnergyPatternsView />;
}
