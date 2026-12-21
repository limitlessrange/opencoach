"use client";

import Link from "next/link";
import { useT } from "@/components/i18n/LangProvider";
import { useFunctions } from "@/lib/functions";
import { PlusIcon, SettingsIcon } from "./Icons";

/**
 * ADR 0028 section 7 (the app's two global actions, ADR 0024 4.2 item 3): `+` (add food: the web add flow for today,
 * whose slot the clock suggests) then Instellingen, in the header of every tab root. From 700 px Instellingen lives in
 * the sidebar (CSS hides the round button), so the header shows `+` only there. Each tab root renders this ONCE.
 */
export function GlobalActions({ className = "", plus = true }: { className?: string; /** false: no `+` (Energie has its own "Wat deed je?"; two plus signs with two meanings on one screen) */ plus?: boolean }) {
  const { common, food } = useT();
  const { flags } = useFunctions();
  return (
    <div className={`ui-actions ${className}`.trim()}>
      {/* ADR 0033 section 3.3: the + goes with Eten */}
      {plus && flags.food && (
        <Link className="ui-addbtn" href="/food/add" aria-label={food.words["food.add"]}>
          <PlusIcon />
        </Link>
      )}
      <Link className="ui-setbtn" href="/settings" aria-label={common.nav.settings}>
        <SettingsIcon />
      </Link>
    </div>
  );
}
