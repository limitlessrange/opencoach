"use client";

import { useState } from "react";
import { Chevron } from "@/components/ui/Chevron";
import { Section } from "@/components/ui/Section";
import { useW } from "@/components/week/useW";
import { deleteNotificationDevice, patchNotificationDevice, type NotificationDevice } from "@/lib/api";
import { TestButton } from "./TestButton";
import { Toggle } from "./Toggle";
import { useN } from "./useN";

/** "1 dec": the day and the short month in the active language. */
export const shortDate = (iso: string, locale: string) => new Date(iso).toLocaleDateString(locale, { day: "numeric", month: "short" });

/** The last attempt failed after the last success (or there never was a success). */
export const isFailing = (d: NotificationDevice): boolean => d.lastFailureAt !== null && (d.lastSuccessAt === null || d.lastFailureAt > d.lastSuccessAt);

/**
 * D79 section 2.2, "Apparaten": a row per device (label, "Dit apparaat" / added date / failing line, Aan or Uit); a row
 * opens in place (a disclosure, `aria-expanded`) with the receive toggle, the test, the dates and the confirmed removal.
 */
export function Devices({
  devices,
  thisId,
  notice,
  onChanged,
  onRemoved,
  onGone,
}: {
  devices: NotificationDevice[];
  /** The id of this browser's device while it holds a subscription, else null. */
  thisId: number | null;
  /** A sentence under the list (the test said a device is gone). */
  notice: string | null;
  onChanged: (device: NotificationDevice) => void;
  onRemoved: (id: number) => void;
  onGone: (id: number) => void;
}) {
  const { n, locale } = useN();
  const { w, t } = useW();
  const { home } = t;
  const [open, setOpen] = useState<number | null>(null);
  const [confirming, setConfirming] = useState<number | null>(null);
  const [notSaved, setNotSaved] = useState(false);
  const [busy, setBusy] = useState<number | null>(null);

  async function setEnabled(d: NotificationDevice, enabled: boolean) {
    setNotSaved(false);
    onChanged({ ...d, enabled });
    try {
      await patchNotificationDevice(d.id, { enabled });
    } catch {
      onChanged(d);
      setNotSaved(true);
    }
  }

  async function remove(d: NotificationDevice) {
    setBusy(d.id);
    setNotSaved(false);
    try {
      await deleteNotificationDevice(d.id);
      setConfirming(null);
      setOpen(null);
      onRemoved(d.id);
    } catch {
      setNotSaved(true);
    } finally {
      setBusy(null);
    }
  }

  return (
    <Section title={n("notify.devices.title")} flush>
      {devices.length === 0 ? (
        <p className="nf-pad ui-sub">{n("notify.devices.empty")}</p>
      ) : (
        <ul className="nf-list">
          {devices.map((d, i) => {
            const isOpen = open === d.id;
            const first = d.id === thisId ? n("notify.device.thisOne") : isFailing(d) ? n("notify.device.failing") : n("notify.device.added", { date: shortDate(d.createdAt, locale) });
            return (
              <li key={d.id} className={`nf-dev${i === 0 ? " st-first" : ""}`}>
                <button type="button" className="st-row nf-devrow" aria-expanded={isOpen} onClick={() => setOpen(isOpen ? null : d.id)}>
                  <span className="nf-devtext">
                    <span>{d.label}</span>
                    <span className="nf-sub">{first}</span>
                    {d.id === thisId && isFailing(d) && <span className="nf-sub">{n("notify.device.failing")}</span>}
                  </span>
                  <span className="st-val">
                    {d.enabled ? n("notify.on") : n("notify.off")}
                    <Chevron />
                  </span>
                </button>
                {isOpen && (
                  <div className="nf-devpanel">
                    <Toggle label={n("notify.device.receive")} checked={d.enabled} onChange={(next) => void setEnabled(d, next)} />
                    {d.enabled && <TestButton deviceId={d.id} onGone={onGone} />}
                    <p className="nf-foot">
                      {n("notify.device.added", { date: shortDate(d.createdAt, locale) })}
                      {d.lastSuccessAt && ` · ${n("notify.device.lastSent", { date: shortDate(d.lastSuccessAt, locale) })}`}
                    </p>
                    {confirming === d.id ? (
                      <div className="nf-confirm" role="group" aria-label={n("notify.device.removeTitle", { label: d.label })}>
                        <p>
                          <strong>{n("notify.device.removeTitle", { label: d.label })}</strong>
                        </p>
                        <p className="ui-sub">{n("notify.device.removeBody")}</p>
                        <div className="nf-actions">
                          <button type="button" className="ui-btn2" onClick={() => setConfirming(null)}>
                            {home.map.cancel}
                          </button>
                          <button type="button" className="ui-btn2" disabled={busy === d.id} aria-busy={busy === d.id} onClick={() => void remove(d)}>
                            {n("notify.device.remove")}
                          </button>
                        </div>
                      </div>
                    ) : (
                      <div className="nf-hairline">
                        <button type="button" className="wk-textbtn wk-del nf-plain" onClick={() => setConfirming(d.id)}>
                          {n("notify.device.remove")}
                        </button>
                      </div>
                    )}
                  </div>
                )}
              </li>
            );
          })}
        </ul>
      )}
      <p className="nf-foot nf-pad">{n("notify.devices.note")}</p>
      {notice && (
        <p role="status" className="nf-foot nf-pad">
          {notice}
        </p>
      )}
      {notSaved && (
        <p role="alert" className="nf-err nf-pad">
          {w("action.notSaved")}
        </p>
      )}
    </Section>
  );
}
