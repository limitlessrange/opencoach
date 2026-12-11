import { ExerciseDetail } from "@/components/coach/ExerciseDetail";

/** ADR 0016 section 7: one library exercise; `?part=<ADR 0009 id>` is the spot it was opened from (Gedaan needs it). */
export default async function ExercisePage({ params, searchParams }: { params: Promise<{ id: string }>; searchParams: Promise<{ part?: string | string[] }> }) {
  const [{ id }, { part }] = await Promise.all([params, searchParams]);
  const one = Array.isArray(part) ? part[0] : part;
  return <ExerciseDetail id={decodeURIComponent(id)} part={one ? one : null} />;
}
