"use client";

import { useCallback, useEffect, useState } from "react";
import { DEVICE_ID_KEY, readEnv, type Env } from "@/lib/notify";

export interface BrowserPush {
  env: Env;
  /** This browser holds a push subscription (it may have lost one the server still lists). */
  subscribed: boolean;
}

/** The id `POST /devices` returned for this browser, kept in localStorage; null when none or storage is unavailable. */
export function readStoredDeviceId(): number | null {
  try {
    const raw = localStorage.getItem(DEVICE_ID_KEY);
    const id = raw === null ? NaN : Number(raw);
    return Number.isInteger(id) ? id : null;
  } catch {
    return null;
  }
}

export function storeDeviceId(id: number | null): void {
  try {
    if (id === null) localStorage.removeItem(DEVICE_ID_KEY);
    else localStorage.setItem(DEVICE_ID_KEY, String(id));
  } catch {
    // private mode: "this device" is then not remembered, the list still works
  }
}

/** Drops this browser's push subscription (after "Verwijderen" on this device). Never throws. */
export async function unsubscribeBrowser(): Promise<void> {
  try {
    const reg = await navigator.serviceWorker.getRegistration();
    const sub = await reg?.pushManager.getSubscription();
    await sub?.unsubscribe();
  } catch {
    // nothing to drop
  }
}

/**
 * D79 section 2.1: what this browser can do and whether it is subscribed. Read after mount (the server has no navigator)
 * and again on page focus and visibility, so coming back from the system settings needs no "check again" button.
 */
export function useBrowserPush() {
  const [state, setState] = useState<BrowserPush | null>(null);
  const [tick, setTick] = useState(0);
  const recheck = useCallback(() => setTick((t) => t + 1), []);

  useEffect(() => {
    const onVisible = () => {
      if (document.visibilityState === "visible") recheck();
    };
    window.addEventListener("focus", recheck);
    document.addEventListener("visibilitychange", onVisible);
    return () => {
      window.removeEventListener("focus", recheck);
      document.removeEventListener("visibilitychange", onVisible);
    };
  }, [recheck]);

  useEffect(() => {
    let live = true;
    void (async () => {
      const env = readEnv();
      let subscribed = false;
      if (env.pushSupported) {
        try {
          const reg = await navigator.serviceWorker.getRegistration();
          subscribed = Boolean(reg && (await reg.pushManager.getSubscription()));
        } catch {
          subscribed = false;
        }
      }
      if (live) setState({ env, subscribed });
    })();
    return () => {
      live = false;
    };
  }, [tick]);

  return { state, recheck };
}
