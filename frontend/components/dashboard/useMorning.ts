"use client";

import { useCallback, useEffect, useRef, useState } from "react";
import { ApiError, getDashboard, putCheckin, type CheckIn, type DashboardDay, type YouVsGarminDay } from "@/lib/api";
import type { Dict } from "@/lib/i18n";
import { useT } from "@/components/i18n/LangProvider";

type Morning = Dict["day"]["morning"];

function saveErrorText(error: unknown, m: Morning): string {
  const status = error instanceof ApiError ? error.status : null;
  if (status === null || status === 502) return m.saveUnreachable;
  if (status === 400) return m.saveRejected;
  return m.saveFailed;
}

interface State {
  /** The day this state belongs to; another day starts from that day's own answer. */
  date: string | null;
  checkin: CheckIn | null;
  strip: YouVsGarminDay[];
  editing: boolean;
  justSaved: boolean;
  /** The draft: the energy picked in the form, not saved yet. */
  energy: number | null;
  saving: boolean;
  error: string | null;
  hint: boolean;
}

const fresh = (day: DashboardDay | null): State => ({
  date: day?.date ?? null,
  checkin: day?.checkin ?? null,
  strip: day?.youVsGarmin ?? [],
  editing: false,
  justSaved: false,
  energy: day?.checkin?.energy ?? null,
  saving: false,
  error: null,
  hint: false,
});

export interface MorningControl extends State {
  /** A check-in is being edited or typed (an open edit, a draft on the empty form, a save under way): the page keeps its day. */
  busy: boolean;
  edit: () => void;
  cancel: () => void;
  setEnergy: (n: number) => void;
  setHint: () => void;
  save: (energy: number) => Promise<void>;
  /** Focus goes back to "Edit" after the next render (the Save button is gone). */
  takeFocusEdit: () => boolean;
  /** Focus goes to the first answer when the form opens (set by Edit, cleared by the form that takes it). */
  takeFocusForm: () => boolean;
}

/**
 * The state of "Your morning" for one day: the check-in, the draft, the save under way, the hint, the error and whether it is being
 * edited. It lives above the layout (Dagen draws one or two columns from 1100 px; crossing the width remounts the blocks), keyed by the
 * day: another day starts from its own answer. A save that answers after the day moved lands nowhere.
 */
export function useMorning(day: DashboardDay | null): MorningControl {
  const m = useT().day.morning;
  const date = day?.date ?? null;
  const [stored, setStored] = useState<State>(() => fresh(day));
  const [savedFor, setSavedFor] = useState<string | null>(null); // the date the last save was stored for
  let st = stored;
  if (stored.date !== date) {
    // derived during render: the new day starts from its own answer; a save that was stored for exactly this day (the server saves a
    // check-in on its own today, which can be the day the page is only now taking) keeps its "saved" line
    st = { ...fresh(day), justSaved: date !== null && savedFor === date };
    setStored(st);
    setSavedFor(null);
  }
  const latest = useRef({ st, m });
  useEffect(() => {
    latest.current = { st, m };
  });
  const focusEdit = useRef(false);
  const focusForm = useRef(false);
  const reread = useRef(0); // only the latest re-read may write the strip
  const takeFocusEdit = useCallback(() => {
    const was = focusEdit.current;
    focusEdit.current = false;
    return was;
  }, []);
  const takeFocusForm = useCallback(() => {
    const was = focusForm.current;
    focusForm.current = false;
    return was;
  }, []);

  const patch = useCallback((forDate: string | null, p: Partial<State> | ((s: State) => Partial<State>)) => {
    setStored((s) => (s.date !== forDate ? s : { ...s, ...(typeof p === "function" ? p(s) : p) }));
  }, []);

  const edit = useCallback(() => {
    focusForm.current = true;
    patch(latest.current.st.date, { justSaved: false, editing: true });
  }, [patch]);
  const cancel = useCallback(() => {
    focusEdit.current = true;
    patch(latest.current.st.date, { editing: false });
  }, [patch]);
  const setEnergy = useCallback((n: number) => patch(latest.current.st.date, { energy: n }), [patch]);
  const setHint = useCallback(() => patch(latest.current.st.date, { hint: true }), [patch]);

  const save = useCallback(
    async (energy: number) => {
      const forDate = latest.current.st.date;
      if (latest.current.st.saving) return;
      patch(forDate, { saving: true, error: null });
      try {
        const next = await putCheckin({ energy });
        // Saved for another day (tab left open past midnight): it is stored, but not this view's check-in.
        setSavedFor(next.date);
        if (next.date !== forDate) {
          // Stored for the server's new day: this page's day is not that one. The edit ends (the page may now take the day it waits
          // with, and reads it anew), the draft goes, and the "saved" line follows to the day that was saved.
          patch(forDate, (s) => ({ justSaved: true, saving: false, editing: false, energy: s.checkin?.energy ?? null }));
          return;
        }
        patch(forDate, { justSaved: true, saving: false });
        // The status line announces the save; focus goes back to Edit (the Save button is gone), not to a second announcement.
        focusEdit.current = true;
        // The strip's last row is this date: show the energy now, then take agreement (the server's call) from a re-read.
        // Until it lands (or if it fails) the agreement clause is dropped when the energy changed.
        patch(forDate, (s) => ({
          checkin: next,
          editing: false,
          strip: s.strip.map((d, i) =>
            i === s.strip.length - 1 ? { ...d, energy: next.energy, agreement: d.energy === next.energy ? d.agreement : null } : d,
          ),
        }));
        const mine = ++reread.current;
        if (forDate !== null) {
          getDashboard(forDate).then(
            (again) => {
              if (mine === reread.current) patch(forDate, { strip: again.youVsGarmin });
            },
            () => {
              // The saved check-in stands; the strip keeps what it has.
            },
          );
        }
      } catch (err) {
        patch(forDate, { saving: false, error: saveErrorText(err, latest.current.m) });
      }
    },
    [patch],
  );

  return {
    ...st,
    busy: st.editing || st.saving || (st.checkin === null && st.energy !== null),
    edit,
    cancel,
    setEnergy,
    setHint,
    save,
    takeFocusEdit,
    takeFocusForm,
  };
}
