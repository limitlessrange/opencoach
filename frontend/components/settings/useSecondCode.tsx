"use client";

import { useEffect, useRef, useState } from "react";
import { useT } from "@/components/i18n/LangProvider";
import { ApiError } from "@/lib/api";
import { normalizeCode } from "@/lib/secondFactor";

export type CodeRefusal = "required" | "invalid" | null;

/**
 * The code field of the three "password again" forms (change password, download, delete; ADR 0049 section 3.6). Nobody has to know beforehand: a form that
 * gets `SECOND_FACTOR_REQUIRED` shows the field under the password and takes the focus; a wrong code (`SECOND_FACTOR_INVALID`) empties it and focuses it
 * again. `value()` is what the call sends: undefined until the field has been asked for, so a person without a second step sends exactly what they always did.
 */
export function useSecondCode() {
  const [asking, setAsking] = useState(false);
  const [code, setCode] = useState("");
  const [tick, setTick] = useState(0);

  return {
    asking,
    code,
    setCode,
    tick,
    /** The code to send, in the server's spelling; undefined when the field was never asked for. */
    value: (): string | undefined => (asking ? normalizeCode(code) : undefined),
    focus: () => setTick((n) => n + 1),
    clear: () => setCode(""),
    /** What a refusal means for the field: "required" opened it, "invalid" emptied it. Anything else is not the field's business. */
    refusal(err: unknown): CodeRefusal {
      const c = err instanceof ApiError ? err.code : null;
      if (c === "SECOND_FACTOR_REQUIRED") {
        setAsking(true);
        setTick((n) => n + 1);
        return "required";
      }
      if (c === "SECOND_FACTOR_INVALID") {
        setCode("");
        setTick((n) => n + 1);
        return "invalid";
      }
      return null;
    },
    reset() {
      setAsking(false);
      setCode("");
    },
  };
}
export type SecondCode = ReturnType<typeof useSecondCode>;

/** The field itself: `second.code`, numeric keyboard, one-time-code autocomplete. */
export function SecondCodeField({ sc, id }: { sc: SecondCode; id: string }) {
  const { second } = useT();
  const input = useRef<HTMLInputElement>(null);
  const { asking, tick } = sc;
  useEffect(() => {
    if (asking && tick > 0) input.current?.focus(); // every ask, empty and wrong answer bumps `tick`: the focus goes to the field
  }, [asking, tick]);
  if (!sc.asking) return null;
  return (
    <div className="auth-field">
      <label htmlFor={id}>{second.code}</label>
      <input
        id={id}
        ref={input}
        name="code"
        type="text"
        inputMode="numeric"
        autoComplete="one-time-code"
        autoCapitalize="characters"
        autoCorrect="off"
        spellCheck={false}
        value={sc.code}
        onChange={(e) => sc.setCode(e.target.value)}
      />
    </div>
  );
}
