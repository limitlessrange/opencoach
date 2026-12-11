import { WorkoutList } from "@/components/workouts/WorkoutList";
import { titleMeta } from "@/lib/i18n/server";

export const generateMetadata = () => titleMeta((t) => t.workouts.pageTitle);

export default function WorkoutsPage() {
  return <WorkoutList />;
}
