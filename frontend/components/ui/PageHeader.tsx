"use client";

import Link from "next/link";
import type { ReactNode } from "react";
import { useT } from "@/components/i18n/LangProvider";
import { GlobalActions } from "./GlobalActions";
import { SettingsIcon } from "./Icons";

/**
 * The large title (v2 §2): "‹ Parent" link for sub-pages (≥ 44 px), the 32 px title, a one-line subtitle, optional
 * meta, and on the roots of Vandaag, Wat werkt and Dagboek the 44 px round Settings button (phone only; from 700 px
 * Settings is in the sidebar).
 */
export function PageHeader({
  title,
  sub,
  deck,
  meta,
  back,
  backPhoneOnly = false,
  backClass,
  settings = false,
  actions = false,
  actionsClass,
  noPlus = false,
}: {
  title: ReactNode;
  sub?: ReactNode;
  /** v4 §3 lede tail on tab roots: the same size in 440 and the same ink, under the 760 title. */
  deck?: ReactNode;
  meta?: ReactNode;
  back?: { href: string; label: string };
  /** Settings is pushed from Today on a phone ("‹ Vandaag"); from 700 px it is in the sidebar and needs no back. */
  backPhoneOnly?: boolean;
  /** An extra class on the back link (a screen that sizes it differently, e.g. Energie's large tap target). */
  backClass?: string;
  settings?: boolean;
  /** Tab roots (ADR 0028 item 7): the global actions `+` · Instellingen (wide: `+` only). Replaces `settings`. */
  actions?: boolean;
  /** An extra class on the actions group (Energie sizes its buttons to the 56 px target). */
  actionsClass?: string;
  /** No `+` in the actions (Energie: its own "Wat deed je?" is the one plus on the screen). */
  noPlus?: boolean;
}) {
  const { common } = useT();
  return (
    <header className="ui-head">
      <div className="ui-head-lead">
        {back && (
          <Link className={`ui-back${backPhoneOnly ? " ui-back-phone" : ""}${backClass ? ` ${backClass}` : ""}`} href={back.href}>
            <span aria-hidden="true">‹&nbsp;</span>
            {back.label}
          </Link>
        )}
        <h1>{title}</h1>
        {deck && <p className="ui-head-deck">{deck}</p>}
        {sub && <p className="ui-head-sub">{sub}</p>}
      </div>
      {meta && <span className="ui-meta">{meta}</span>}
      {actions && <GlobalActions className={actionsClass} plus={!noPlus} />}
      {settings && !actions && (
        <Link className="ui-setbtn" href="/settings" aria-label={common.nav.settings}>
          <SettingsIcon />
        </Link>
      )}
    </header>
  );
}
