// The E5 contract fixtures (docs/adr/0034-fixtures/, made by the backend's shape tests at 2026-12-07 13:55Z): read as they are, never
// retyped here. Tests set TZ to Europe/Amsterdam, so 13:45Z shows as 14:45.
import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { vi } from "vitest";

const DIR = resolve(__dirname, "../../../docs/adr/0034-fixtures");

export type Fixture = Record<string, unknown> & { date: string; moments: Record<string, unknown>[]; check: unknown };

export const fixture = (name: string): Fixture => JSON.parse(readFileSync(resolve(DIR, `${name}.json`), "utf8")) as Fixture;

/** The ADR 0035 contract fixtures (docs/adr/0035-fixtures/, clock 2026-12-07T15:00:00Z = 16:00 in Amsterdam): `battery-day-*`, `battery-put-*`, `energy-consent-*`. */
const DIR35 = resolve(__dirname, "../../../docs/adr/0035-fixtures");
export const fixture35 = (name: string): Fixture => JSON.parse(readFileSync(resolve(DIR35, `${name}.json`), "utf8")) as Fixture;

/**
 * The clock of the fixtures: 2026-12-07 13:55Z (14:55 in Amsterdam). Only Date and the timeouts are faked, and the fake clock also runs
 * with real time (`shouldAdvanceTime`): Testing Library's own `waitFor` drains with a `setTimeout(0)` that would never fire otherwise.
 */
export function clock(iso = "2026-12-07T13:55:00Z") {
  vi.useFakeTimers({ toFake: ["Date", "setTimeout", "clearTimeout"], shouldAdvanceTime: true });
  vi.setSystemTime(new Date(iso));
}
