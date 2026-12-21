// ADR 0033 contract fixtures (docs/adr/0033-fixtures/, produced by the backend's strict shape tests) as test data.
import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import type { BodyData, FoodDay, FunctionsView, ManualWorkout, Status, Weight } from "@/lib/api";

const read = <T>(name: string): T => JSON.parse(readFileSync(resolve(__dirname, "../../../docs/adr/0033-fixtures", name), "utf8")) as T;

export const checkinStatus = (name: "none" | "energy1" | "energy2" | "energy3" | "energy4" | "pain-bad" | "spot-no-checkin"): Status => read<Status>(`status-checkin-${name}.json`);
export const functionsNone = (): FunctionsView => read<FunctionsView>("functions-none.json");
export const functionsPending = (): FunctionsView => read<FunctionsView>("functions-pending.json");
export const weightManual = (): Weight => read<Weight>("weight-manual-points.json");
export const manualWorkouts = (): { workouts: ManualWorkout[] } => read<{ workouts: ManualWorkout[] }>("manual-workouts-list.json");
export const foodNeedsBody = (): FoodDay => read<FoodDay>("food-target-needs-body.json");
export const foodBodyTarget = (): FoodDay => read<FoodDay>("food-body-target.json");
export const foodBody = (): { body: BodyData } => read<{ body: BodyData }>("food-body.json");

/** The day the ADR fixtures were produced for; a test pins its clock here. */
export const ADR_DAY = "2026-12-05";
