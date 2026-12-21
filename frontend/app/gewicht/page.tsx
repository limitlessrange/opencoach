import { Suspense } from "react";
import { WeightView } from "@/components/weight/WeightView";
import { titleMeta } from "@/lib/i18n/server";

export const generateMetadata = () => titleMeta((t) => t.week.words["weight.title"]);

export default function GewichtPage() {
  return (
    // useSearchParams (?saved=1 after the pace form) needs a Suspense boundary so the shell can be prerendered.
    <Suspense fallback={null}>
      <WeightView />
    </Suspense>
  );
}
