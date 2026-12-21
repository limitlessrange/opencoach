import { Suspense } from "react";
import { CoachPage } from "@/components/chat/CoachPage";
import { titleMeta } from "@/lib/i18n/server";

export const generateMetadata = () => titleMeta((t) => t.week.words["chat.title"]);

export default function Coach() {
  // useSearchParams (?text= prefill) needs a Suspense boundary so the shell can be prerendered.
  return (
    <Suspense fallback={null}>
      <CoachPage />
    </Suspense>
  );
}
