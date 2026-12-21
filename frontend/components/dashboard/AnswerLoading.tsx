"use client";

import { useT } from "@/components/i18n/LangProvider";

/** The answer area at its final size while the day loads (U12, C14): no shimmer, no skeleton, no layout shift. */
export function AnswerLoading() {
  const { day } = useT();
  return (
    <section className="ui-read ui-s5 day-answer" data-state="loading" aria-label={day.readiness}>
      <p className="ui-sub" role="status">
        {day.loading.reading}
      </p>
    </section>
  );
}
