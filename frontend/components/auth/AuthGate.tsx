"use client";

import { useEffect } from "react";
import { setDraftOwner } from "@/components/food/addDraft";
import { getSession } from "@/lib/auth";
import { redirectOnPasswordChangeRequired, redirectOnUnauthenticated } from "@/lib/authRedirect";

/**
 * ADR 0018 section 7: asks /api/auth/session once per page load. Auth enabled and no session -> /login?next=...
 * Auth disabled (local dev) or a session check that fails: nothing happens, the page's own calls decide (a 401
 * UNAUTHENTICATED there redirects too). Renders nothing.
 */
export function AuthGate() {
  useEffect(() => {
    let cancelled = false;
    getSession().then(
      (s) => {
        if (cancelled) return;
        // ADR 0022 F26.3: whose the kept food text is (the username; "" on a server without logins)
        setDraftOwner(s.authEnabled ? (s.user?.username ?? null) : "");
        if (!s.authEnabled) return;
        if (!s.authenticated) redirectOnUnauthenticated();
        else if (s.user?.mustChangePassword) redirectOnPasswordChangeRequired();
      },
      () => {},
    );
    return () => {
      cancelled = true;
    };
  }, []);
  return null;
}
