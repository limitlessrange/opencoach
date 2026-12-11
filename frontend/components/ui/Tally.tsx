import { useT } from "@/components/i18n/LangProvider";

/** `on` of `n` as squares (filled = it happened). The words say it too, for screen readers. */
export function Tally({ on, n }: { on: number; n: number }) {
  const { day } = useT();
  return (
    <span className="ui-tally">
      <span className="ui-sr">
        {day.ui.times(on, n)}
      </span>
      <span aria-hidden="true">
        {Array.from({ length: n }, (_, i) => (
          <i key={i} data-on={i < on ? "" : undefined} />
        ))}
      </span>
    </span>
  );
}
