"use client";

import { useKeyedRead } from "@/components/useKeyedRead";
import { getSession } from "@/lib/auth";

/** Whether the signed-in user is an ADMIN (false while unknown and on any failure: the user wording is the safe one). */
export function useAdmin(): boolean {
  const { outcome } = useKeyedRead<boolean>("is-admin", () => getSession().then((s) => s.user?.role === "ADMIN"));
  return outcome === true;
}
