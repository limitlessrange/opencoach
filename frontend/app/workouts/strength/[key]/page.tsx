import { ExerciseView } from "@/components/strength/ExerciseView";
import { decodeKey } from "@/lib/strength";

export default async function StrengthExercisePage({ params }: { params: Promise<{ key: string }> }) {
  const { key } = await params;
  return <ExerciseView exerciseKey={decodeKey(key)} />;
}
