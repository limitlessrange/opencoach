// ADR 0024 4.5: the Vandaag disclosure is closed by default. Test files that look at what is behind it start with it open
// (what the person's device remembers): `beforeEach(openToday)`. tests/status/TodayGoal.test.tsx covers the default.
import { MORE_KEY } from "@/lib/todayGoal";

export const openToday = (): void => localStorage.setItem(MORE_KEY, "1");
