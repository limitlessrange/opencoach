import { useId } from "react";
import { MARK_RING, MARK_TIP } from "@/components/ui/Icons";

/**
 * The big OpenCoach lockup of the auth pages (docs/design/brand/login.md): a faint cut-off ghost mark behind the
 * viewport's top right, the 76 px mark and the name. The entry animation is pure CSS (auth.css) and plays once, when this
 * block first mounts; the classes never change, so errors, busy and typing never restart it. The mark and ghost are
 * decorative: the name is the text.
 */
export function AuthBrand({ name }: { name: string }) {
  const maskId = `auth-sweep-${useId().replace(/[^a-zA-Z0-9_-]/g, "")}`;
  return (
    <>
      <svg className="auth-ghost" viewBox="0 0 100 100" fill="currentColor" aria-hidden="true" focusable="false">
        <path d={MARK_RING} />
        <path d={MARK_TIP} />
      </svg>
      <p className="auth-brand">
        <svg className="auth-mark" viewBox="0 0 100 100" fill="currentColor" aria-hidden="true" focusable="false">
          <defs>
            <mask id={maskId} maskUnits="userSpaceOnUse" x="0" y="0" width="100" height="100">
              <circle className="auth-sweep" cx="50" cy="50" r="38" pathLength={100} fill="none" stroke="#fff" strokeWidth="28" />
            </mask>
          </defs>
          <path d={MARK_RING} mask={`url(#${maskId})`} />
          <path className="auth-tip" d={MARK_TIP} />
        </svg>
        <span className="auth-name">{name}</span>
      </p>
    </>
  );
}
