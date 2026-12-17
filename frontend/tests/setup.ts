import "@testing-library/jest-dom/vitest";
import { cleanup } from "@testing-library/react";
import { afterEach, beforeEach, vi } from "vitest";
import { clearDraft } from "@/components/food/addDraft";
import { forgetGarminMode } from "@/lib/api";
import { forgetCheckinQueue } from "@/lib/checkinSaver";
import { forgetDisplay } from "@/lib/display";
import { forgetFunctions } from "@/lib/functions";
import { registerDictionary, setActiveLang } from "@/lib/i18n";
import { en } from "@/lib/i18n/en";
import { nl } from "@/lib/i18n/nl";

// Production loads one dictionary per language lazily; tests have both at hand.
registerDictionary("nl", nl);
registerDictionary("en", en);

// Existing tests assert English copy; Dutch (the product default) is tested explicitly with setActiveLang("nl").
beforeEach(() => setActiveLang("en"));

afterEach(() => {
  cleanup();
  clearDraft(); // the unsent food input is module state (ADR 0022 F17.3): no test sees another's
  forgetGarminMode(); // the manual-entry hint is module state too (O3 fix W10)
  forgetFunctions(); // so is the shared read of /api/functions (ADR 0033 O4)
  forgetDisplay(); // and the display choice of /api/display, with its cookie and `<html data-display>` (ADR 0034 section 1.5)
  forgetCheckinQueue(); // the day's check-in queue is module state (v5 §13.5): no test sees another's
  vi.unstubAllGlobals();
});
