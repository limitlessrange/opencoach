import { EnergyDayView } from "@/components/energy/EnergyDayView";
import { isIsoDate } from "@/lib/dates";
import { titleMeta } from "@/lib/i18n/server";

export const generateMetadata = () => titleMeta((t) => t.energy.words["energy.title"]);

/**
 * `/energie` is today; `/energie?date=<yesterday>` is yesterday (ADR 0034 section 6). Anything that is not a date is today.
 * `/energie?check=1` (ADR 0035 section 11.13, the tap on the evening reminder) is not read here: the page reads it once from the address
 * when it mounts (`useEnergyDay`), so a page that stays mounted or comes back later never sees an old value.
 */
export default async function EnergiePage({ searchParams }: { searchParams: Promise<{ date?: string | string[] }> }) {
  const params = await searchParams;
  const raw = params.date;
  const date = typeof raw === "string" && isIsoDate(raw) ? raw : undefined;
  return <EnergyDayView key={date ?? "today"} date={date} />;
}
