"use client";

import { useRouter, useSearchParams } from "next/navigation";
import { PageHeader } from "@/components/ui/PageHeader";
import { useDayChange } from "@/components/useDayChange";
import { dateLabel } from "@/lib/food";
import { loadError } from "@/lib/errors";
import { AddPanel } from "./AddPanel";
import { useF } from "./useF";
import { useFoodDay } from "./useFoodDay";
import { useSavedMeals } from "./useSavedMeals";
import { useShownDay, useStayed } from "./useShownDay";
import "@/components/week/week.css";
import "./food.css";

/**
 * The add flow as a page: web below a content width of 940 (food.md 4.1). `?date=` = another day, `?name=` = Snel with a name.
 * Left open over midnight it still adds to the day it was opened for, and after an add it goes on as that day's page (ADR 0048 R27,
 * #280): the title names the day and the way back leads to it.
 */
function FoodAddPage({ date, keepDay, name, photo }: { date: string | null; keepDay: (day: string) => void; name: string | null; photo: boolean }) {
  const { f, t } = useF();
  const router = useRouter();
  const { state, reread, retry } = useFoodDay(date);
  const stayed = useStayed({ date, onScreen: state.kind === "ready" ? state.day.date : null, reread, keepDay });
  const changed = () => {
    if (!stayed()) void reread();
  };
  const saved = useSavedMeals();
  const isToday = date === null;
  const back = isToday ? "/food" : `/food?date=${date}`;
  const title = isToday ? f("food.add.title") : f("food.add.titleDay", { date: dateLabel(date) });
  const header = <PageHeader title={title} back={{ href: back, label: f("food.title") }} />;

  if (state.kind === "loading") {
    return (
      <>
        {header}
        <main className="ui-main fa-page" data-state="loading" aria-busy="true">
          <p role="status" className="ui-sr">
            {t.status.loading}
          </p>
          <div className="ui-skel fa-skel-seg" />
          <div className="ui-skel fa-skel-field" />
          <div className="ui-skel fa-skel-field" />
        </main>
      </>
    );
  }
  if (state.kind === "error") {
    return (
      <>
        {header}
        <main className="ui-main fa-page" data-state="error">
          <p className="fd-problem" role="alert">
            {loadError(state.error, f("food.loadError"))}
          </p>
          <button type="button" className="wk-primary fd-retry" onClick={retry}>
            {f("food.retry")}
          </button>
        </main>
      </>
    );
  }
  return (
    <>
      {header}
      <main className="ui-main fa-page" data-state="ready">
        <AddPanel
          date={state.day.date}
          isToday={isToday}
          planned={state.day.plannedMeals.filter((p) => !p.logged)}
          docked={false}
          savedMeals={saved}
          onChanged={changed}
          onCancel={() => router.push(back)}
          quick={name ? { n: 1, form: { name } } : null}
          photoRequest={photo && !name ? { n: 1 } : null}
        />
      </main>
    </>
  );
}

export function FoodAddView() {
  const params = useSearchParams();
  const param = params.get("date");
  const today = useDayChange();
  const { date, pageKey, keep } = useShownDay(param, today, "/food/add");
  return <FoodAddPage key={pageKey} date={date} keepDay={keep} name={params.get("name")} photo={params.get("photo") === "1"} />;
}
