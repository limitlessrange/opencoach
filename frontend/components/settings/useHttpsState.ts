"use client";

import { useSyncExternalStore } from "react";
import { httpsState, pageHref, type SecurityState } from "@/lib/admin";

const nothing = () => () => {};
/** The address the page was opened at, read after mount (null while rendering on the server and on the first pass). */
const noHref = () => null;

/** The Verbinding state of the address this page was opened at; null until it is known (server render, first pass). */
export function useHttpsState(): SecurityState | null {
  const where = useSyncExternalStore(nothing, pageHref, noHref);
  return where === null ? null : httpsState(new URL(where));
}
