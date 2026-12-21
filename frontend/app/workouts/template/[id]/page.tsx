import { notFound } from "next/navigation";
import { WorkoutTemplatePage } from "@/components/workouts/WorkoutTemplatePage";

/** ADR 0026 section 4: the person's own workout (a template), as opposed to /workouts/[id] (a recorded activity). */
export default async function TemplatePage({ params }: { params: Promise<{ id: string }> }) {
  const { id } = await params;
  if (!/^\d+$/.test(id)) notFound();
  return <WorkoutTemplatePage id={Number(id)} />;
}
