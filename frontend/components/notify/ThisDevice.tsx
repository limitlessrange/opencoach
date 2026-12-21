"use client";

import { useState } from "react";
import { Section } from "@/components/ui/Section";
import { getVapidKey, isDemoRefusal, patchNotificationDevice, postNotificationDevice, type NotificationDevice } from "@/lib/api";
import { T } from "@/lib/i18n";
import { blockedHelp, labelParts, needsInstall, urlBase64ToUint8Array } from "@/lib/notify";
import { useW } from "@/components/week/useW";
import { TestButton } from "./TestButton";
import type { BrowserPush } from "./useBrowserPush";
import { useN } from "./useN";

/**
 * D79 section 2.1, "Op dit apparaat": ONE of six states, decided in this order: install hint (iPhone/iPad outside the home
 * screen), no Push API, permission blocked, not subscribed here (the one Primary), subscribed with the device on, subscribed
 * with the device off. The permission prompt comes only from the tap on "Meldingen aanzetten" (acceptance 11).
 */
export function ThisDevice({
  browser,
  device,
  dailyCap,
  recheck,
  onSubscribed,
  onChanged,
  onGone,
}: {
  browser: BrowserPush | null;
  /** The server's row for this browser: only when the browser holds a subscription AND the stored id is in the list. */
  device: NotificationDevice | null;
  dailyCap: number;
  recheck: () => void;
  onSubscribed: (device: NotificationDevice) => void;
  onChanged: (device: NotificationDevice) => void;
  onGone: (id: number) => void;
}) {
  const { n, lang } = useN();
  const { w } = useW();
  const [busy, setBusy] = useState(false);
  const [failed, setFailed] = useState<boolean | "demo">(false); // "demo": ADR 0044 D12
  const [notSaved, setNotSaved] = useState(false);

  async function enable() {
    if (!browser) return;
    setBusy(true);
    setFailed(false);
    try {
      // The prompt first, straight from the tap: Safari and Firefox only prompt inside the tap's user activation, which
      // the awaits below would use up.
      const permission = await Notification.requestPermission();
      if (permission !== "granted") return;
      const { publicKey } = await getVapidKey();
      const reg = await navigator.serviceWorker.register("/sw.js");
      await navigator.serviceWorker.ready;
      const sub = (await reg.pushManager.getSubscription()) ?? (await reg.pushManager.subscribe({ userVisibleOnly: true, applicationServerKey: urlBase64ToUint8Array(publicKey) }));
      const json = sub.toJSON();
      const p256dh = json.keys?.p256dh;
      const auth = json.keys?.auth;
      if (!json.endpoint || !p256dh || !auth) throw new Error("incomplete subscription");
      const parts = labelParts(browser.env, { homeScreen: n("notify.device.homeScreen"), app: n("notify.device.app"), unknown: n("notify.device.unknown") });
      const label = parts.where ? n("notify.device.label", parts) : parts.device;
      onSubscribed(await postNotificationDevice({ endpoint: json.endpoint, keys: { p256dh, auth }, label, language: lang }));
    } catch (err) {
      setFailed(isDemoRefusal(err) ? "demo" : true);
    } finally {
      setBusy(false);
      recheck();
    }
  }

  async function turnOn() {
    if (!device) return;
    setBusy(true);
    setNotSaved(false);
    try {
      await patchNotificationDevice(device.id, { enabled: true });
      onChanged({ ...device, enabled: true });
    } catch {
      setNotSaved(true);
    } finally {
      setBusy(false);
    }
  }

  let body;
  if (!browser) {
    body = <div className="ui-skel nf-skel" aria-hidden="true" />;
  } else if (needsInstall(browser.env)) {
    body = (
      <>
        <p>{n("notify.install")}</p>
        <p className="ui-sub">{n("notify.install.more")}</p>
      </>
    );
  } else if (!browser.env.pushSupported) {
    body = <p>{n("notify.unsupported")}</p>;
  } else if (browser.env.permission === "denied") {
    body = (
      <>
        <p>{n("notify.blocked")}</p>
        <p className="ui-sub">{n(`notify.blocked.${blockedHelp(browser.env)}`)}</p>
      </>
    );
  } else if (!device) {
    body = (
      <>
        <p>{n("notify.enable.intro", { n: dailyCap })}</p>
        <button type="button" className="ui-btn" disabled={busy} aria-busy={busy} onClick={() => void enable()}>
          {n("notify.enable")}
        </button>
        {failed && (
          <p role="alert" className="nf-err">
            {failed === "demo" ? T().auth.demo.readOnly : n("notify.enable.failed")}
          </p>
        )}
      </>
    );
  } else if (device.enabled) {
    body = (
      <>
        <p>{n("notify.here.on")}</p>
        <TestButton deviceId={device.id} onGone={onGone} />
      </>
    );
  } else {
    body = (
      <>
        <p>{n("notify.here.off")}</p>
        <button type="button" className="wk-textbtn nf-plain" disabled={busy} aria-busy={busy} onClick={() => void turnOn()}>
          {n("notify.here.turnOn")}
        </button>
        {notSaved && (
          <p role="alert" className="nf-err">
            {w("action.notSaved")}
          </p>
        )}
      </>
    );
  }

  return (
    <Section title={n("notify.here.title")}>
      <div className="nf-here" data-state={browser ? undefined : "loading"}>
        {body}
      </div>
    </Section>
  );
}
