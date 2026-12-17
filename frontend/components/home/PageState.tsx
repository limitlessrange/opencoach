import Link from "next/link";
import type { ReactNode } from "react";
import { PageHeader } from "@/components/ui/PageHeader";
import { useT } from "@/components/i18n/LangProvider";
import { loadError, plainError, UNREACHABLE } from "@/lib/errors";
import "./page-state.css";

type Back = { href: string; label: string };

/**
 * v2 §10 Loading: static `band` skeleton blocks in the final layout (no shimmer), the words for assistive tech only.
 * The header stays, so the page never jumps when the data lands.
 */
export function PageLoading({ title, back, text, actions = false, header }: { title: string; back?: Back; text: string; actions?: boolean; header?: ReactNode }) {
  return (
    <>
      {header ?? <PageHeader title={title} back={back} actions={actions} />}
      <main className="ui-main" data-state="loading">
        <section className="hm-skel" aria-label={title} aria-busy="true">
          <p role="status" className="ui-sr">
            {text}
          </p>
          <div className="ui-skel hm-skel-a" />
          <div className="ui-skel hm-skel-b" />
          <div className="ui-skel hm-skel-c" />
        </section>
      </main>
    </>
  );
}

/**
 * v2 §10 Error: a title, the cause in plain words, an ink "Probeer opnieuw" and, when the server cannot be reached,
 * a ghost "Serveradres aanpassen" (Settings). No tinted box.
 */
export function PageError({
  title,
  back,
  error,
  onRetry,
  fallback,
  actions = false,
  header,
}: {
  title: string;
  back?: Back;
  error: unknown;
  onRetry: () => void;
  fallback: string;
  /** A tab root: the header carries the global actions `+` · Instellingen (ADR 0028 item 7). */
  actions?: boolean;
  /** Replaces the large title (a Verloop segment page keeps its segment bar in every state, so nothing jumps). */
  header?: ReactNode;
}): ReactNode {
  const { home, v2 } = useT();
  const unreachable = plainError(error, fallback) === UNREACHABLE;
  return (
    <>
      {header ?? <PageHeader title={title} back={back} actions={actions} />}
      <main className="ui-main" data-state="error">
        <section className="ui-panel hm-error">
          {unreachable && <h2 className="ui-takeaway">{v2.errorTitle}</h2>}
          <p className="hm-problem" role="alert">
            {loadError(error, fallback)}
          </p>
          <div className="hm-error-actions">
            <button type="button" className="ui-btn" onClick={onRetry}>
              {home.retry}
            </button>
            {unreachable && (
              <Link className="ui-btn2" href="/settings">
                {v2.changeServer}
              </Link>
            )}
          </div>
        </section>
      </main>
    </>
  );
}
