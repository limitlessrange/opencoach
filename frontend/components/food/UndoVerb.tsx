"use client";

import { useState } from "react";
import { ApiError, deleteFoodEntry } from "@/lib/api";
import { Spinner } from "./FoodBits";
import { useF } from "./useF";

/** Deletes the entries one by one; a 404 counts as done (D75 section 3). Returns the ids that are left. */
export async function deleteEntries(ids: number[]): Promise<number[]> {
  const left: number[] = [];
  for (const id of ids) {
    try {
      await deleteFoodEntry(id);
    } catch (e) {
      if (!(e instanceof ApiError && e.status === 404)) left.push(id);
    }
  }
  return left;
}

/**
 * "Ongedaan maken" under a result line (ADR 0022 F20.3, D75 section 3): deletes exactly the entries the add or copy created.
 * No timer: it lives as long as its result line (the caller drops it with the line). A failure keeps what is left and offers
 * "Opnieuw" for those ids.
 */
export function UndoVerb({ ids, name, onUndone }: { ids: number[]; name: string; onUndone: () => void }) {
  const { f } = useF();
  const [left, setLeft] = useState(ids);
  const [busy, setBusy] = useState(false);
  const [failed, setFailed] = useState(false);

  async function undo() {
    setBusy(true);
    setFailed(false);
    const remaining = await deleteEntries(left);
    setBusy(false);
    setLeft(remaining);
    if (remaining.length === 0) onUndone();
    else setFailed(true);
  }

  return (
    <div className="fd-undo">
      <button type="button" className="wk-textbtn fa-verb fd-undobtn" disabled={busy} aria-label={f("food.undo.spoken", { name })} onClick={() => void undo()}>
        {busy && <Spinner />}
        {f("food.undo")}
      </button>
      {failed && (
        <p className="fa-err" role="alert">
          {f("food.saveFailed")} ·{" "}
          <button type="button" className="wk-textbtn fa-verb" onClick={() => void undo()}>
            {f("food.saveRetry")}
          </button>
        </p>
      )}
    </div>
  );
}
