"use client";

import { useEffect, useRef, useState, type FormEvent } from "react";
import { useT } from "@/components/i18n/LangProvider";
import { Section } from "@/components/ui/Section";
import {
  createUser,
  deleteUser,
  listUsers,
  resetUserPassword,
  resetUserSecondFactor,
  setUserDisabled,
  type AdminUser,
  type UserRole,
} from "@/lib/admin";
import { ApiError, isDemoRefusal } from "@/lib/api";
import { getSession, MAX_PASSWORD_BYTES, MIN_PASSWORD_LENGTH, passwordBytes } from "@/lib/auth";
import { loadError } from "@/lib/errors";
import { DASH, formatDateTime } from "@/lib/format";
import { T, type Dict } from "@/lib/i18n";
import { fill } from "@/lib/planWords";
import "./users.css";

/** Where a result line shows: in the row it is about, in the add form, or under the list (the row is gone). */
type Notice = { kind: "ok" | "error"; text: string; at: number | "add" | "list" };
type Pending = { kind: "disable" | "delete" | "reset" | "second"; id: number };

/** The section is hidden for a non-admin (403 ADMIN_REQUIRED) and with auth off or an older backend (404). */
const isHidden = (e: unknown): boolean =>
  e instanceof ApiError && (e.status === 404 || (e.status === 403 && e.code === "ADMIN_REQUIRED"));

/** One sentence per failure: the ADR 0019 words for a known code, otherwise a plain unreachable / something-wrong line. */
export function userErrorText(e: unknown, t: Dict): string {
  if (e instanceof ApiError) {
    if (e.status === null || e.status === 502) return t.settings.unreachable;
    if (isDemoRefusal(e)) return t.auth.demo.readOnly;
    if (e.code === "PASSWORD_TOO_SHORT") return t.auth.account.tooShort(MIN_PASSWORD_LENGTH);
    if (e.code === "PASSWORD_TOO_LONG") return t.auth.account.tooLong;
    const known = e.code ? (t.admin.err as Record<string, string>)[e.code] : undefined;
    if (known) return known;
  }
  return t.settings.somethingWrong;
}

export function UsersCard() {
  const t = useT();
  const u = t.admin.users;
  const [users, setUsers] = useState<AdminUser[] | null>(null);
  const [me, setMe] = useState<string | null>(null);
  // Nothing is asked or drawn for anyone but an admin: the session decides first (no flash for a user, no call at all).
  const [isAdmin, setIsAdmin] = useState(false);
  const [hidden, setHidden] = useState(false);
  const [loadFailure, setLoadFailure] = useState<string | null>(null);
  const [notice, setNotice] = useState<Notice | null>(null);
  const [pending, setPending] = useState<Pending | null>(null);
  const [resetPw, setResetPw] = useState("");
  const [busy, setBusy] = useState(false);
  const [username, setUsername] = useState("");
  const [password, setPassword] = useState("");
  const [role, setRole] = useState<UserRole>("USER");
  const [addOpen, setAddOpen] = useState(false);
  const noticeRef = useRef<HTMLParagraphElement>(null);
  // Focus moves into an opened confirm and back to the row button that opened it (system.md 4.5; WCAG 2.4.3).
  const confirmRef = useRef<HTMLDivElement & HTMLFormElement>(null);
  const triggerRef = useRef<HTMLElement | null>(null);
  const addRef = useRef<HTMLButtonElement>(null);

  const [attempt, setAttempt] = useState(0);

  // One effect loads the list; `attempt` re-runs it (Retry, or a user that vanished under us).
  useEffect(() => {
    if (!isAdmin) return;
    let cancelled = false;
    listUsers().then(
      (list) => {
        if (cancelled) return;
        setUsers(list);
        setLoadFailure(null);
      },
      (e) => {
        if (cancelled) return;
        if (isHidden(e)) setHidden(true);
        else setLoadFailure(loadError(e, T().settings.somethingWrong));
      },
    );
    return () => {
      cancelled = true;
    };
  }, [isAdmin, attempt]);

  useEffect(() => {
    let cancelled = false;
    getSession().then(
      (s) => {
        if (cancelled) return;
        setMe(s.user?.username ?? null);
        if (s.user?.role === "ADMIN") setIsAdmin(true);
        else setHidden(true);
      },
      () => !cancelled && setHidden(true),
    );
    return () => {
      cancelled = true;
    };
  }, []);

  useEffect(() => {
    if (notice?.kind === "error") noticeRef.current?.focus();
  }, [notice]);

  useEffect(() => {
    if (pending) {
      confirmRef.current?.querySelector<HTMLElement>("input, button")?.focus();
      return;
    }
    const back = triggerRef.current;
    triggerRef.current = null;
    if (back?.isConnected && !(back as HTMLButtonElement).disabled) back.focus();
    else if (back) (noticeRef.current ?? addRef.current)?.focus();
  }, [pending]);

  // An admin sees nothing until the list (or its error) is there: no lone "Laden…" line, no placeholder to shift.
  if (hidden || (users === null && !loadFailure)) return null;

  const fail = (e: unknown, at: Notice["at"] = "list") => {
    setNotice({ kind: "error", text: userErrorText(e, t), at });
    if (e instanceof ApiError && e.code === "USER_NOT_FOUND") setAttempt((n) => n + 1);
  };

  async function add(e: FormEvent) {
    e.preventDefault();
    setNotice(null);
    if (passwordBytes(password) > MAX_PASSWORD_BYTES) return setNotice({ kind: "error", text: t.auth.account.tooLong, at: "add" });
    setBusy(true);
    try {
      const created = await createUser(username, password, role);
      setUsers((list) => [...(list ?? []), created]);
      setNotice({ kind: "ok", text: u.add.done(created.username), at: "add" });
      setUsername("");
      setPassword("");
      setRole("USER");
    } catch (err) {
      fail(err, "add");
      setPassword("");
    } finally {
      setBusy(false);
    }
  }

  async function run(id: number, action: () => Promise<void>, done?: () => void) {
    setNotice(null);
    setBusy(true);
    try {
      await action();
      done?.();
      setPending(null);
      setResetPw("");
    } catch (err) {
      fail(err, id);
      setResetPw(""); // a rejected initial password is not kept, as in the add form
    } finally {
      setBusy(false);
    }
  }

  const patch = (id: number, change: Partial<AdminUser>) =>
    setUsers((list) => (list ?? []).map((x) => (x.id === id ? { ...x, ...change } : x)));

  const toggle = (x: AdminUser) =>
    run(
      x.id,
      () => setUserDisabled(x.id, !x.disabled),
      () => patch(x.id, { disabled: !x.disabled }),
    );
  const remove = (x: AdminUser) =>
    run(
      x.id,
      () => deleteUser(x.id),
      () => setUsers((list) => (list ?? []).filter((y) => y.id !== x.id)),
    );
  // ADR 0049 section 3.6: the list is read again after the answer (the server is the truth; 409 CANNOT_CHANGE_SELF says its own words).
  const resetSecond = (x: AdminUser) =>
    run(
      x.id,
      () => resetUserSecondFactor(x.id),
      () => {
        patch(x.id, { secondFactor: false });
        setAttempt((n) => n + 1);
      },
    );
  const reset = (x: AdminUser, e: FormEvent) => {
    e.preventDefault();
    if (passwordBytes(resetPw) > MAX_PASSWORD_BYTES) return setNotice({ kind: "error", text: t.auth.account.tooLong, at: x.id });
    void run(
      x.id,
      () => resetUserPassword(x.id, resetPw),
      () => {
        patch(x.id, { mustChangePassword: true });
        setNotice({ kind: "ok", text: u.resetPasswordDone(x.username), at: x.id });
      },
    );
  };

  const ask = (kind: Pending["kind"], id: number, trigger: HTMLElement) => {
    triggerRef.current = trigger;
    setNotice(null);
    setResetPw("");
    setPending({ kind, id });
  };

  const noticeLine = (at: Notice["at"]) =>
    notice?.at === at && (
      <p
        ref={noticeRef}
        tabIndex={-1}
        className={`auth-notice auth-notice-${notice.kind}`}
        role={notice.kind === "error" ? "alert" : "status"}
      >
        {notice.text}
      </p>
    );
  // A row's result line falls back to under the list once that row is gone (deleted, or USER_NOT_FOUND reloaded it).
  const orphan = typeof notice?.at === "number" && !users?.some((x) => x.id === notice.at);

  /* Cancel first, the consequence verb second (v4 §5 web confirms, as "Sleutel verwijderen"). */
  const cancel = (
    <button type="button" className="ui-btn2" onClick={() => setPending(null)}>
      {u.extra.cancel}
    </button>
  );

  // One user = one ruled row in a single column (Settings is 38rem wide at every width): name, then the five facts
  // as label/value pairs on a shared grid so they line up down the list, then the row's verbs. It stays a <table>
  // (one row header per user, a header per fact for screen readers); the explicit roles keep that semantics while
  // CSS lays the rows out as grids (adrianroselli.com, "Tables, CSS Display Properties, and ARIA").
  const fact = (label: string, value: string, className = "") => (
    <td role="cell" className={`usr-fact ${className}`.trim()}>
      <span className="usr-k" aria-hidden="true">
        {label}
      </span>
      <span className="usr-v">{value}</span>
    </td>
  );

  return (
    <Section title={u.title}>
      {loadFailure && (
        <div className="settingsAction">
          <p className="settingsErrorText" role="alert">
            {loadFailure}
          </p>
          <button
            type="button"
            className="ui-btn2"
            onClick={() => {
              setLoadFailure(null);
              setAttempt((n) => n + 1);
            }}
          >
            {t.settings.retry}
          </button>
        </div>
      )}
      {users !== null && (
        <>
          {users.length === 0 ? (
            <p className="settingsHint">{u.extra.empty}</p>
          ) : (
            <table className="usr-table" role="table">
              <thead className="usr-sr" role="rowgroup">
                <tr role="row">
                  <th scope="col" role="columnheader">{u.col.username}</th>
                  <th scope="col" role="columnheader">{u.col.role}</th>
                  <th scope="col" role="columnheader">{u.col.status}</th>
                  <th scope="col" role="columnheader">{u.col.garmin}</th>
                  <th scope="col" role="columnheader">{u.col.lastSync}</th>
                  <th scope="col" role="columnheader">{u.col.created}</th>
                  <th scope="col" role="columnheader">{u.extra.actions}</th>
                </tr>
              </thead>
              <tbody role="rowgroup">
                {users.map((x) => {
                  const own = me !== null && x.username === me;
                  const open = pending?.id === x.id ? pending.kind : null;
                  const nameId = `usr-n-${x.id}`;
                  // The verbs are the same in every row; the username (and, on your own row, why they are off) is
                  // their description, so a screen reader hears whom a button acts on.
                  const described = own ? `${nameId} usr-self` : nameId;
                  return (
                    <tr key={x.id} role="row" className={x.disabled ? "usr-row usr-off" : "usr-row"}>
                      <th scope="row" role="rowheader" className="usr-who">
                        <span className="usr-name" id={nameId}>
                          {x.username}
                        </span>
                        {own && <span className="usr-you"> ({u.extra.you})</span>}
                        {x.mustChangePassword && <span className="usr-badge">{u.mustChangeBadge}</span>}
                        {x.secondFactor && <span className="usr-badge">{t.second.adminOn}</span>}
                      </th>
                      {fact(u.col.role, u.role[x.role])}
                      {fact(u.col.status, x.disabled ? u.status.disabled : u.status.active, "usr-status")}
                      {fact(u.col.garmin, x.hasGarminKey ? u.garmin.linked : u.garmin.none)}
                      {fact(u.col.lastSync, x.lastSyncAt ? formatDateTime(x.lastSyncAt) : u.lastSyncNever)}
                      {fact(u.col.created, formatDateTime(x.createdAt) || DASH)}
                      <td role="cell" className="usr-actions">
                        <div className="usr-btns">
                          <button
                            type="button"
                            className={x.disabled ? "usr-act" : "usr-act wk-del"}
                            disabled={busy || own}
                            aria-describedby={described}
                            aria-expanded={x.disabled ? undefined : open === "disable"}
                            onClick={(e) => (x.disabled ? void toggle(x) : ask("disable", x.id, e.currentTarget))}
                          >
                            {x.disabled ? u.enable : u.disable}
                          </button>
                          <button
                            type="button"
                            className="usr-act"
                            disabled={busy || own}
                            aria-describedby={described}
                            aria-expanded={open === "reset"}
                            onClick={(e) => ask("reset", x.id, e.currentTarget)}
                          >
                            {u.resetPassword}
                          </button>
                          {x.secondFactor && !own && (
                            <button
                              type="button"
                              className="usr-act wk-del"
                              disabled={busy}
                              aria-describedby={described}
                              aria-expanded={open === "second"}
                              onClick={(e) => ask("second", x.id, e.currentTarget)}
                            >
                              {t.second.adminReset}
                            </button>
                          )}
                          <button
                            type="button"
                            className="usr-act usr-del wk-del"
                            disabled={busy || own}
                            aria-describedby={described}
                            aria-expanded={open === "delete"}
                            onClick={(e) => ask("delete", x.id, e.currentTarget)}
                          >
                            {u.delete}
                          </button>
                        </div>
                        {own && (
                          <p id="usr-self" className="usr-note">
                            {t.admin.err.CANNOT_CHANGE_SELF}
                          </p>
                        )}
                        {open === "disable" && (
                          <div ref={confirmRef} className="st-confirm usr-confirm" role="group" aria-label={`${u.disable} ${x.username}`}>
                            <p>{u.disableConfirm(x.username)}</p>
                            <div className="st-formrow st-formrow-start">
                              {cancel}
                              <button type="button" className="st-outline" disabled={busy} onClick={() => void toggle(x)}>
                                {u.disable}
                              </button>
                            </div>
                          </div>
                        )}
                        {open === "second" && (
                          <div ref={confirmRef} className="st-confirm usr-confirm" role="group" aria-label={`${t.second.adminReset} ${x.username}`}>
                            <p className="usr-consequence">{fill(t.second.adminResetConfirm, { name: x.username })}</p>
                            <div className="st-formrow st-formrow-start">
                              {cancel}
                              <button type="button" className="st-outline" disabled={busy} onClick={() => void resetSecond(x)}>
                                {t.second.adminReset}
                              </button>
                            </div>
                          </div>
                        )}
                        {open === "delete" && (
                          <div ref={confirmRef} className="st-confirm usr-confirm" role="group" aria-label={`${u.delete} ${x.username}`}>
                            <p className="usr-consequence">{u.deleteConfirm(x.username)}</p>
                            <div className="st-formrow st-formrow-start">
                              {cancel}
                              <button type="button" className="st-outline" disabled={busy} onClick={() => void remove(x)}>
                                {u.delete}
                              </button>
                            </div>
                          </div>
                        )}
                        {open === "reset" && (
                          <form ref={confirmRef} className="st-confirm usr-confirm" onSubmit={(e) => reset(x, e)}>
                            <div className="auth-field">
                              <label htmlFor={`usr-reset-${x.id}`}>{u.resetPassword}</label>
                              <input
                                id={`usr-reset-${x.id}`}
                                type="password"
                                autoComplete="new-password"
                                required
                                value={resetPw}
                                onChange={(e) => setResetPw(e.target.value)}
                              />
                            </div>
                            <div className="st-formrow">
                              {cancel}
                              <button type="submit" className="ui-btn2" disabled={busy}>
                                {t.auth.account.submit}
                              </button>
                            </div>
                          </form>
                        )}
                        {noticeLine(x.id)}
                      </td>
                    </tr>
                  );
                })}
              </tbody>
            </table>
          )}
          {noticeLine("list")}
          {orphan && notice && noticeLine(notice.at)}
          {/* Adding someone is rare: a row that opens its form, as "Wachtwoord wijzigen" in Account (no ink button
              at rest, v4 §5). Not a <details>: that is a second "group" next to the row confirms. The done line stays
              inside the open form, next to what was just filled in. */}
          <div className="usr-add">
            <button
              ref={addRef}
              type="button"
              className="auth-row usr-addrow"
              aria-expanded={addOpen}
              aria-controls="usr-add-form"
              onClick={() => setAddOpen((o) => !o)}
            >
              <span id="usr-add-title">{u.add.title}</span>
            </button>
            <form
              id="usr-add-form"
              className="auth-form"
              hidden={!addOpen}
              onSubmit={add}
              aria-labelledby="usr-add-title"
            >
              <div className="auth-field">
                <label htmlFor="usr-username">{u.col.username}</label>
                <input
                  id="usr-username"
                  type="text"
                  autoComplete="off"
                  autoCapitalize="none"
                  autoCorrect="off"
                  spellCheck={false}
                  required
                  aria-describedby="usr-username-hint"
                  value={username}
                  onChange={(e) => setUsername(e.target.value)}
                />
                <p id="usr-username-hint" className="auth-hint">
                  {u.add.usernameHint}
                </p>
              </div>
              <div className="auth-field">
                <label htmlFor="usr-password">{u.add.password}</label>
                <input
                  id="usr-password"
                  type="password"
                  autoComplete="new-password"
                  required
                  value={password}
                  onChange={(e) => setPassword(e.target.value)}
                />
              </div>
              <div className="auth-field">
                <label htmlFor="usr-role">{u.col.role}</label>
                <select id="usr-role" value={role} onChange={(e) => setRole(e.target.value as UserRole)}>
                  <option value="USER">{u.role.USER}</option>
                  <option value="ADMIN">{u.role.ADMIN}</option>
                </select>
              </div>
              {noticeLine("add")}
              <div className="auth-formrow">
                <button type="submit" className="ui-btn2" disabled={busy}>
                  {u.add.submit}
                </button>
              </div>
            </form>
          </div>
        </>
      )}
    </Section>
  );
}
