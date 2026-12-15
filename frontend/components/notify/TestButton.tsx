"use client";

import { useState } from "react";
import { isDemoRefusal, postDeviceTest, type DeviceTestResult } from "@/lib/api";
import { T } from "@/lib/i18n";
import { useN, type NotifyKey } from "./useN";

type Outcome = { key: NotifyKey; status?: number | null; reason?: string | null; gone?: boolean; demo?: boolean };

/** D79 section 2.2: 404/410 = gone (the row leaves), 429 = wait, any other refusal shows the status and reason as sent. */
export function classify(r: DeviceTestResult): Outcome {
  if (r.ok) return { key: "notify.test.sent" };
  if (r.status === 404 || r.status === 410) return { key: "notify.test.gone", gone: true };
  if (r.status === 429) return { key: "notify.test.wait" };
  return { key: "notify.test.refused", status: r.status, reason: r.reason };
}

/**
 * "Testmelding sturen" for one device: busy while it runs, the result in a polite live region under the button.
 * `onGone` runs for a 404/410 (the parent drops the device and keeps the sentence).
 */
export function TestButton({ deviceId, onGone }: { deviceId: number; onGone: (id: number) => void }) {
  const { n } = useN();
  const [busy, setBusy] = useState(false);
  const [outcome, setOutcome] = useState<Outcome | null>(null);

  async function run() {
    setBusy(true);
    setOutcome(null);
    try {
      const result = classify(await postDeviceTest(deviceId));
      setOutcome(result);
      if (result.gone) onGone(deviceId);
    } catch (err) {
      setOutcome({ key: "notify.test.failed", demo: isDemoRefusal(err) });
    } finally {
      setBusy(false);
    }
  }

  return (
    <div className="nf-test">
      <button type="button" className="ui-btn2" disabled={busy} aria-busy={busy} onClick={() => void run()}>
        {n("notify.test")}
      </button>
      <p role="status" aria-live="polite" className="ui-sub nf-result">
        {outcome === null ? "" : outcome.demo ? T().auth.demo.readOnly : n(outcome.key, { status: outcome.status ?? "", reason: outcome.reason ?? "" })}
      </p>
    </div>
  );
}
