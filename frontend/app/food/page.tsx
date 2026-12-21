import { Suspense } from "react";
import { FoodView } from "@/components/food/FoodView";
import { serverT, titleMeta } from "@/lib/i18n/server";

export const generateMetadata = () => titleMeta((t) => t.food.words["food.title"]);

export default async function FoodPage() {
  const t = await serverT();
  return (
    // useSearchParams (?date=) needs a Suspense boundary so the shell can be prerendered.
    <Suspense fallback={<main className="fd-page" data-state="loading" aria-busy="true"><p className="fd-eyebrow">{t.food.words["food.eyebrow.today"]}</p></main>}>
      <FoodView />
    </Suspense>
  );
}
