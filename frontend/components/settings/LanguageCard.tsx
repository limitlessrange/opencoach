"use client";

import { useLang, useT } from "@/components/i18n/LangProvider";
import { Section } from "@/components/ui/Section";
import { Segmented } from "@/components/ui/Segmented";
import { parseLang } from "@/lib/i18n";

/** The one language control (Level 8): NL or EN, saved on tap (cookie `gc-lang`). */
export function LanguageCard() {
  const { lang, setLang } = useLang();
  const { common } = useT();
  return (
    <Section title={common.language.title}>
      <Segmented
        className="st-lang"
        legend={common.language.title}
        hideLegend
        name="gc-lang"
        value={lang}
        onChange={(v) => setLang(parseLang(v))}
        options={[
          { value: "nl", label: common.language.nl },
          { value: "en", label: common.language.en },
        ]}
      />
      <p className="ui-sub">{common.language.note}</p>
    </Section>
  );
}
