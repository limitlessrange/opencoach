import { EnergyDayView } from "@/components/energy/EnergyDayView";
import { isIsoDate } from "@/lib/dates";
import { titleMeta } from "@/lib/i18n/server";

export const generateMetadata = () => titleMeta((t) => t.energy.words["energy.title"]);

/** `/energie` is today; `/energie?date=<yesterday>` is yesterday (ADR 0034 section 6). Anything that is not a date is today. */
export default async function EnergiePage({ searchParams }: { searchParams: Promise<{ date?: string | string[] }> }) {
  const raw = (await searchParams).date;
  const date = typeof raw === "string" && isIsoDate(raw) ? raw : undefined;
  return <EnergyDayView key={date ?? "today"} date={date} />;
}
