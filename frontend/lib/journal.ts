// Journal catalogue and pure helpers (ADR 0010 section 1, docs/adr/0010-journal-items.json; tests/journal/catalogue.test.ts
// keeps this list equal to that file). The backend sends structured fields only; every sentence is built here.
import { T } from "@/lib/i18n";
import type { Journal, JournalDay, JournalEntry, JournalGroup, JournalItem } from "@/lib/api";

export interface JournalItemInfo {
  id: JournalItem;
  group: JournalGroup;
  name: string;
  /** Lower-case form inside a sentence ("After sports massage"). */
  inline: string;
  bodyParts: boolean;
}

const GROUP_IDS: JournalGroup[] = ["RECOVERY_CARE", "LIFESTYLE", "STRESS_MOOD"];

/** Group labels come from the dictionary of the active language (read at use, so a language switch shows at once). */
export const JOURNAL_GROUPS: { id: JournalGroup; name: string }[] = GROUP_IDS.map((id) => ({
  id,
  get name() {
    return T().journal.groups[id];
  },
}));

type ItemLabels = { name: string; inline: string };
const labelsOf = (id: string): ItemLabels | undefined => (T().journal.items as Record<string, ItemLabels>)[id];

/** Catalogue order = display order. Labels are getters: they follow the active language. */
const item = (id: JournalItem, group: JournalGroup, bodyParts: boolean): JournalItemInfo => ({
  id,
  group,
  bodyParts,
  get name() {
    return labelsOf(id)?.name ?? id;
  },
  get inline() {
    return labelsOf(id)?.inline ?? id;
  },
});

export const JOURNAL_ITEMS: JournalItemInfo[] = [
  item("SPORTS_MASSAGE", "RECOVERY_CARE", true),
  item("SAUNA", "RECOVERY_CARE", false),
  item("STRETCHING", "RECOVERY_CARE", true),
  item("PHYSIO", "RECOVERY_CARE", true),
  item("FOAM_ROLLING", "RECOVERY_CARE", true),
  item("COLD_EXPOSURE", "RECOVERY_CARE", false),
  item("ALCOHOL", "LIFESTYLE", false),
  item("LATE_CAFFEINE", "LIFESTYLE", false),
  item("LATE_MEAL", "LIFESTYLE", false),
  item("SCREEN_IN_BED", "LIFESTYLE", false),
  item("STRESSFUL_DAY", "STRESS_MOOD", false),
  item("TRAVEL", "STRESS_MOOD", false),
  item("ILL", "STRESS_MOOD", false),
];

const BY_ID = new Map(JOURNAL_ITEMS.map((i) => [i.id, i]));

/** Unknown ids (a newer backend) fall back to a readable form instead of throwing. */
export function itemInfo(id: string): JournalItemInfo {
  return (
    BY_ID.get(id as JournalItem) ?? {
      id: id as JournalItem,
      group: "LIFESTYLE",
      name: id.charAt(0) + id.slice(1).toLowerCase().replace(/_/g, " "),
      inline: id.toLowerCase().replace(/_/g, " "),
      bodyParts: false,
    }
  );
}

export const itemName = (id: string) => itemInfo(id).name;
export const itemsOf = (group: JournalGroup) => JOURNAL_ITEMS.filter((i) => i.group === group);

/** "Today" / "Yesterday" in the active language. */
export const dayLabel = (day: "today" | "yesterday") => T().journal.day[day];

export const dayOf = (journal: Journal, day: "today" | "yesterday"): JournalDay => journal[day];
export const entryFor = (day: JournalDay, item: JournalItem): JournalEntry | undefined => day.entries.find((e) => e.item === item);

/** "15:10" from a local ISO date-time. */
export const clockOf = (iso: string) => iso.slice(11, 16);
