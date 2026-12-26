import Link from "next/link";
import { useT } from "@/components/i18n/LangProvider";
import { Chevron } from "@/components/ui/Chevron";
import { Disclosure } from "@/components/ui/Disclosure";
import { ListRow } from "@/components/ui/List";
import type { TodayEntry } from "@/lib/api";
import type { Dict } from "@/lib/i18n";
import { bodyPartName } from "@/lib/bodyParts";
import { nb } from "@/lib/food";

/** "Sore, moderate" for a rating; null when the row holds only an answer. */
function rating(e: TodayEntry, body: Dict["day"]["body"]): string | null {
  const text = [e.kind && body.kind[e.kind], e.severity && body.severity[e.severity]].filter((x): x is string => !!x).join(", ");
  return text ? text.charAt(0).toUpperCase() + text.slice(1) : null;
}

/**
 * The viewed date's body entries (ADR 0009 section 8) as rows of "That day": one link row with the count; the entries
 * themselves one tap deeper. Logging happens on the body page.
 */
export function DayBodyRows({ entries }: { entries: TodayEntry[] }) {
  const { body } = useT().day;
  return (
    <>
      <ListRow>
        {entries.length === 0 ? (
          <Link href="/body" className="ui-rowlink">
            {body.nothingLogged} <Chevron />
          </Link>
        ) : (
          <Disclosure tone="row" summary={<span>{body.spotsLogged(entries.length)}</span>}>
            <ul className="dayBodyList">
              {entries.map((e) => {
                const r = rating(e, body);
                return (
                  <li key={e.part}>
                    <span>{bodyPartName(e.part)}</span>
                    <span className="ui-sub">{nb([r, e.answer && body.answered(body.answer[e.answer])].filter((x) => x).join(" · "))}</span>
                  </li>
                );
              })}
            </ul>
          </Disclosure>
        )}
      </ListRow>
      {entries.length > 0 && (
        <ListRow>
          <Link href="/body" className="ui-rowlink">
            {body.logOrChange} <Chevron />
          </Link>
        </ListRow>
      )}
    </>
  );
}
