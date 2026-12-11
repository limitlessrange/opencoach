import { Suspense } from "react";
import { WelkomPreview } from "@/components/onboarding/WelkomPreview";

/** D94: the live Vandaag of flow step 2, loaded in an inert iframe so Vandaag's own layout follows the box's width. */
export default function PreviewPage() {
  return (
    <Suspense fallback={null}>
      <WelkomPreview />
    </Suspense>
  );
}
