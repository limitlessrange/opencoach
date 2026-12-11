import { Suspense } from "react";
import { FoodAddView } from "@/components/food/FoodAddView";
import { titleMeta } from "@/lib/i18n/server";

export const generateMetadata = () => titleMeta((t) => t.food.words["food.add.title"]);

export default function FoodAddPage() {
  return (
    // useSearchParams (?date=, ?name=) needs a Suspense boundary so the shell can be prerendered.
    <Suspense fallback={null}>
      <FoodAddView />
    </Suspense>
  );
}
