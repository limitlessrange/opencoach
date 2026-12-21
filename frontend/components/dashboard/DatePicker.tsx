import type { ReactNode } from "react";
import { useT } from "@/components/i18n/LangProvider";
import { MIN_DATE } from "@/lib/dates";

interface Props {
  /** The page heading (C1): the day, e.g. "Thursday 19 November". */
  heading: string;
  /**
   * C1's short form for narrow screens ("Thu 19 Nov"). Both forms are in the h1 and CSS shows one (display: none
   * hides the other from assistive tech too). Omitted or equal to `heading`: one form only.
   */
  headingShort?: string;
  /** The date shown; null while it is not known yet (first load without a date). */
  date: string | null;
  isToday: boolean;
  onPrevious: () => void;
  onNext: () => void;
  onToday: () => void;
  /** Quiet line(s) under the heading, e.g. the sync time. */
  children?: ReactNode;
}

/**
 * The page header of Day details (system.md section 2): "‹ day ›" together on the left (44 x 44 chevrons around the day
 * as the page's h1), then "Today" (only when not on today) and the sync line on the right. At 360 the sync line sits
 * under "Today", so a past day's header is 44 px plus one meta line, not two 44 px rows.
 */
export function DatePicker({ heading, headingShort, date, isToday, onPrevious, onNext, onToday, children }: Props) {
  const t = useT();
  const unknown = date === null;
  const twoForms = headingShort !== undefined && headingShort !== heading;
  return (
    <header className="ui-head dp">
      <div className="ui-head-lead dp-lead" role="group" aria-label={t.day.picker.chooseDay}>
        <button
          type="button"
          className="dayStep"
          data-step="previous"
          onClick={onPrevious}
          disabled={unknown || date <= MIN_DATE}
          aria-label={t.day.picker.previous}
        >
          <span aria-hidden="true">‹</span>
        </button>
        {/* No live region until the day is known: the no-param load would announce "Today" and then the day name. */}
        <h1 aria-live={date === null ? undefined : "polite"}>
          {twoForms ? (
            <>
              <span className="dayLong">{heading}</span>
              <span className="dayShort">{headingShort}</span>
            </>
          ) : (
            heading
          )}
        </h1>
        <button
          type="button"
          className="dayStep"
          data-step="next"
          onClick={onNext}
          disabled={unknown || isToday}
          aria-label={t.day.picker.next}
        >
          <span aria-hidden="true">›</span>
        </button>
      </div>
      <div className="ui-meta dp-meta">
        {!isToday && !unknown && (
          <button type="button" className="dp-today" onClick={onToday}>
            {t.common.nav.today}
          </button>
        )}
        {children}
      </div>
    </header>
  );
}
