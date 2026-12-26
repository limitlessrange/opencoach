"use client";

import Link from "next/link";
import { usePathname, useSearchParams } from "next/navigation";
import { nav } from "@/lib/authRedirect";
import { Suspense, useEffect, useLayoutEffect, useState, type ReactNode } from "react";
import { useT } from "@/components/i18n/LangProvider";
import { rememberPage } from "@/lib/lastPage";
import { getOnboarding, type FunctionName } from "@/lib/api";
import { WELKOM_PATH } from "@/lib/onboarding";
import { refreshDisplay, useStartScreen } from "@/lib/display";
import type { StartScreen } from "@/lib/displayCookie";
import { refreshFunctions, useFunctions, type Flags } from "@/lib/functions";
import { Chevron } from "./Chevron";
import { PageHeader } from "./PageHeader";
import { BrandIcon, CairnIcon, CoachIcon, DaysIcon, EnergyIcon, FoodIcon, SettingsIcon, WeekIcon } from "./Icons";

/** v3 §2: the Vandaag tab icon is the cairn, filled when selected and an outline when not. */
const TodayIcon = ({ current }: { current: boolean }) => <CairnIcon filled={current} />;

/**
 * ADR 0028 section 1 (the app's IA, ADR 0024) and ADR 0034 section 1.2: Vandaag · [Energie] · Coach · [Eten] · [Week] ·
 * Verloop (Energie first while it is the start screen). A tab stays current on its sub-routes. /workouts, /journal and /body
 * are Verloop segments now (their own nav items are gone, the URLs stay). Wat werkt is a pushed page (/insights), reached
 * from Vandaag.
 */
const TABS = [
  { href: "/", key: "today", also: ["/cijfers", "/presteren", "/herstel", "/slaap", "/insights", "/gewicht"], icon: TodayIcon },
  { href: "/energie", key: "energy", also: [], icon: EnergyIcon, fn: "energy" },
  { href: "/coach", key: "coach", also: [], icon: CoachIcon },
  { href: "/food", key: "food", also: [], icon: FoodIcon, fn: "food" },
  { href: "/week", key: "week", also: [], icon: WeekIcon, fn: "week" },
  { href: "/verloop", key: "days", also: ["/day", "/workouts", "/journal", "/body", "/exercises"], icon: DaysIcon },
] as const;

/** ADR 0033 section 3.3: the routes an off function hides (a direct URL or stale link shows `fn.hidden.<fn>` instead). */
const ROUTES: Record<FunctionName, string[]> = { week: ["/week"], food: ["/food"], weight: ["/gewicht"], energy: ["/energie"] };

/**
 * ADR 0034 section 1.2: six tabs (Energie, Eten and Week all on) would break the five-tab rule of a phone, so below 700 px
 * Week leaves the bar (CSS, `data-compact`) and is reached from Vandaag's "Gepland" row. Regular width shows all six.
 */
export const sixTabs = (flags: Flags): boolean => flags.energy && flags.food && flags.week;

/** The tabs to draw, in order: Energie moves to the front while it is the start screen. */
export function orderedTabs(flags: Flags, start: StartScreen, preview: boolean) {
  const list = preview ? [...TABS] : TABS.filter((t) => !("fn" in t) || flags[t.fn]);
  if (start !== "ENERGY" || !flags.energy) return list;
  const energy = list.find((t) => t.key === "energy");
  return energy ? [energy, ...list.filter((t) => t !== energy)] : list;
}

const SETTINGS = "/settings";

const within = (pathname: string, base: string) => pathname === base || pathname.startsWith(`${base}/`);

/** The off function whose route this is, else null. */
export function hiddenRoute(pathname: string, flags: Flags): FunctionName | null {
  return (Object.keys(ROUTES) as FunctionName[]).find((fn) => !flags[fn] && ROUTES[fn].some((r) => within(pathname, r))) ?? null;
}

/** The tab of the current page; a nested page keeps its section current. A hidden route has none. */
function activeTab(pathname: string, flags: Flags): string | null {
  if (within(pathname, SETTINGS)) return SETTINGS;
  if (hiddenRoute(pathname, flags)) return null;
  const tab = TABS.find((t) => (t.href === "/" ? pathname === "/" : within(pathname, t.href)) || t.also.some((a) => within(pathname, a)));
  return tab?.href ?? null;
}

/**
 * D93 "Hidden routes": the function's name with back to Vandaag, one left-aligned line, and the link to Instellingen ›
 * Functies. Never centred, never a dead end.
 */
function HiddenRoute({ fn }: { fn: FunctionName }) {
  const { common, onboarding, energy } = useT();
  const o = onboarding.words;
  return (
    <>
      <PageHeader title={fn === "energy" ? energy.words["fn.energy"] : o[`fn.${fn}`]} back={{ href: "/", label: common.nav.today }} />
      <main className="ui-main fn-hidden">
        <p className="fn-hidden-p">{fn === "energy" ? energy.words["fn.hidden.energy"] : o[`fn.hidden.${fn}`]}</p>
        <Link className="fn-hidden-link" href="/settings/functies">
          {o["fn.hidden.link"]}
          <Chevron />
        </Link>
      </main>
    </>
  );
}

const BODY = "/body";

/**
 * Tells the shell that this page was opened from Vandaag (`?from=today`). Mounted on `/body` only: reading the search
 * params there keeps every other page free of the Suspense boundary, and the nav itself is never mounted anew.
 */
function FromToday({ onChange }: { onChange: (fromToday: boolean) => void }) {
  const fromToday = useSearchParams().get("from") === "today";
  // before the paint: a tap on Vandaag never lights Verloop first (a page opened at this address does until it is hydrated)
  useLayoutEffect(() => {
    onChange(fromToday);
    return () => onChange(false);
  }, [fromToday, onChange]);
  return null;
}

/**
 * The shared chrome (v4 D20/D22): ONE nav, last in the DOM. Below 700 px it is the flat full-width tab bar with the
 * five tabs (Settings is the round corner button on the tab roots); from 700 px the same nav is the 220 px floating
 * sidebar with the one-colour wordmark, the five items and Instellingen at the bottom (no sync line: the top line's
 * "Bijgewerkt ↻" is the one freshness readout). CSS only, so the two never show together.
 */
export function AppShell({ children }: { children: ReactNode }) {
  const pathname = usePathname();
  const { flags: stored, status } = useFunctions();
  const start = useStartScreen();
  // Energie is off by default in the store, so until the read has answered (idle, loading, failed) nothing is "off": its
  // route is never hidden then, and its tab is drawn while the start screen (from the `gc-display` cookie) is Energie.
  const unsure = status !== "ready";
  const flags = { ...stored, energy: stored.energy || (unsure && start === "ENERGY") };
  const routeFlags = { ...flags, energy: flags.energy || unsure };
  // #320: "Er doet iets pijn" opens the pain map over Vandaag and saving returns there, so the nav stays on Vandaag.
  const [fromToday, setFromToday] = useState(false);
  const active = fromToday ? "/" : activeTab(pathname, routeFlags);
  const hidden = hiddenRoute(pathname, routeFlags);
  // The login page is outside the app: no navigation to pages that would send you straight back (ADR 0018).
  const outside = within(pathname, "/login") || within(pathname, "/password");
  // ADR 0033 D94: the flow draws its own inert preview of the chrome, and its Vandaag preview (an iframe) none at all.
  const flow = within(pathname, WELKOM_PATH);
  // ADR 0032 section 1: the feedback form sends the first segment of the last page outside Instellingen (memory only).
  useEffect(() => rememberPage(pathname), [pathname]);
  // ADR 0033 section 10: the functions are read when the shell mounts and again whenever the window gets focus; every
  // switch, answer, consent and key write re-reads through the same store.
  // E63: the preview (an iframe below /welkom) is fed by the flow and reads nothing of its own.
  const preview = flow && pathname !== WELKOM_PATH;
  useEffect(() => {
    if (outside || preview) return;
    // ADR 0034 section 1.5: the display choices follow the person to every device: read with the functions
    void refreshFunctions();
    void refreshDisplay();
    const onFocus = () => {
      void refreshFunctions();
      void refreshDisplay();
    };
    window.addEventListener("focus", onFocus);
    return () => window.removeEventListener("focus", onFocus);
  }, [outside, preview]);
  // ADR 0033 section 2.4: at start a person still in the flow (a closed tab, another device) is taken back to it. Any
  // non-200 of GET /api/onboarding is no flow; /welkom itself reads and decides.
  useEffect(() => {
    if (outside || flow) return;
    let live = true;
    void getOnboarding().then((v) => live && v.show && nav.to(WELKOM_PATH));
    return () => {
      live = false;
    };
  }, [outside, flow]);
  if (outside || (flow && pathname !== WELKOM_PATH)) return <div className="ui-shell">{children}</div>;
  if (flow) return <div className="ui-shell ob-shell">{children}</div>;
  return (
    <div className="ui-shell">
      {within(pathname, BODY) && (
        <Suspense fallback={null}>
          <FromToday onChange={setFromToday} />
        </Suspense>
      )}
      <div className="ui-content">{hidden ? <HiddenRoute fn={hidden} /> : children}</div>
      <ShellNav flags={flags} active={active} start={start} />
    </div>
  );
}

/** The chrome's one nav (tab bar below 700 px, sidebar from 700 px). In the flow it is the inert preview: no Instellingen, `inert`, hidden from assistive tech. */
export function ShellNav({
  flags,
  active,
  start = "TODAY",
  preview = false,
  phone = false,
}: {
  flags: Flags;
  active: string | null;
  start?: StartScreen;
  preview?: boolean;
  phone?: boolean;
}) {
  const { common, week, food, energy } = useT();
  const labels = {
    today: common.nav.today,
    energy: energy.words["fn.energy"],
    coach: week.words["chat.title"],
    food: food.words["food.title"],
    week: week.words["nav.week"],
    days: common.nav.days,
  };
  const tabs = orderedTabs(flags, start, preview);
  const compactSix = sixTabs(flags);
  return (
    <nav className={preview ? `ui-nav ob-nav${phone ? " ob-nav-phone" : ""}` : "ui-nav"} aria-label={common.nav.label} {...(preview ? { inert: true, "aria-hidden": true } : {})}>
      <span className="ui-brandrow">
        <BrandIcon />
        <span className="ui-brand">{common.brand}</span>
      </span>
      <ul className="ui-tabs">
        {tabs.map((t) => {
          const on = !("fn" in t) || flags[t.fn];
          return (
            <li key={t.href} {...(preview ? { "data-on": on } : {})} {...(compactSix && t.key === "week" ? { "data-compact": "off" } : {})}>
              <Link href={t.href} tabIndex={preview ? -1 : undefined} aria-current={t.href === active ? "page" : undefined}>
                <t.icon current={t.href === active} />
                <span>{labels[t.key]}</span>
              </Link>
            </li>
          );
        })}
      </ul>
      {!preview && (
        <Link className="ui-nav-settings" href={SETTINGS} aria-current={active === SETTINGS ? "page" : undefined}>
          <SettingsIcon />
          <span>{common.nav.settings}</span>
        </Link>
      )}
    </nav>
  );
}
