import { Suspense } from "react";
import { WorkoutDetailView } from "@/components/workouts/WorkoutDetailView";

export default async function WorkoutPage({ params }: { params: Promise<{ id: string }> }) {
  const { id } = await params;
  // useSearchParams (?feel=1, D79) needs a Suspense boundary.
  return (
    <Suspense fallback={null}>
      <WorkoutDetailView id={id} />
    </Suspense>
  );
}
