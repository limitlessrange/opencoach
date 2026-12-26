import type { Flags } from "@/lib/functions";

/**
 * The empty chat names only parts that are on (ADR 0033 §12.5, 2026-12-24, #188): the key of the `onboarding` row that replaces ADR 0021's
 * `chat.empty`, or null when that one holds. Weekplan and Gewicht decide.
 */
export const emptyChatKey = ({ week, weight }: Flags) =>
  week && weight ? null : week ? "chat.empty.noWeight" : weight ? "chat.empty.noWeek" : "chat.empty.training";

/** The same for `chat.intro.body`, what the coach asks first: the fixed sessions and times are Weekplan's (E51), what you eat is Eten's. */
export const chatIntroKey = ({ week, food }: Flags) =>
  week && food ? null : week ? "chat.intro.body.noFood" : food ? "chat.intro.body.noWeek" : "chat.intro.body.goals";
