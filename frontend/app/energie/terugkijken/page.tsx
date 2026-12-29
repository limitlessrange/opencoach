import { EnergyWeekView } from "@/components/energy/EnergyWeek";
import { titleMeta } from "@/lib/i18n/server";

export const generateMetadata = () => titleMeta((t) => t.energy.words["energy.week.title"]);

/** `/energie/terugkijken`: the last seven days and the last twelve weeks (ADR 0034 section 23). The step is not kept and is not in the address. */
export default function WeekPage() {
  return <EnergyWeekView />;
}
