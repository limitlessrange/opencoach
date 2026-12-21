import type { Metadata, Viewport } from "next";
import { cookies } from "next/headers";
import { LangProvider } from "@/components/i18n/LangProvider";
import { FunctionsSeed } from "@/components/ui/FunctionsSeed";
import { DISPLAY_COOKIE, dataDisplayOf, dataModeOf, dataThemeOf, parseDisplayCookie } from "@/lib/displayCookie";
import { FN_COOKIE, parseFnCookie } from "@/lib/fnCookie";
import { AppShell } from "@/components/ui/AppShell";
import { INTRO_SCRIPT } from "@/lib/introScript";
import { loadDictionary } from "@/lib/i18n";
import { serverLang, serverT } from "@/lib/i18n/server";
import { AuthGate } from "@/components/auth/AuthGate";
import { fontVariables } from "./fonts";
import "./globals.css";
import "./ui.css";
import "@/components/v2/v2.css";

/**
 * v5 §3: `theme-color` = `bg` of the effective mode (docs/design/v5/system.md §2.1), edge-to-edge under the iOS safe
 * areas. With the mode following the system there is one entry per (scheme x contrast), the most specific first; with a
 * forced mode (the `gc-display` cookie, V5-2) only that mode's two colours (contrast on / off) are listed. The values are
 * the four `--bg` tokens of app/globals.css (tests/look.test.ts keeps them equal).
 */
export async function generateViewport(): Promise<Viewport> {
  const mode = dataModeOf((await cookies()).get(DISPLAY_COOKIE)?.value);
  const themeColor =
    mode === "dark"
      ? [{ media: "(prefers-contrast: more)", color: "#000000" }, { color: "#0B0E14" }]
      : mode === "light"
        ? [{ media: "(prefers-contrast: more)", color: "#EBEFF4" }, { color: "#F2F5F8" }]
        : [
            { media: "(prefers-color-scheme: dark) and (prefers-contrast: more)", color: "#000000" },
            { media: "(prefers-color-scheme: light) and (prefers-contrast: more)", color: "#EBEFF4" },
            { media: "(prefers-color-scheme: dark)", color: "#0B0E14" },
            { media: "(prefers-color-scheme: light)", color: "#F2F5F8" },
          ];
  return { themeColor, viewportFit: "cover" };
}

export async function generateMetadata(): Promise<Metadata> {
  const t = await serverT();
  return {
    title: { default: "OpenCoach", template: "%s · OpenCoach" },
    description: t.common.metaDescription,
    appleWebApp: { capable: true, title: "OpenCoach", statusBarStyle: "default" },
  };
}

export default async function RootLayout({ children }: LayoutProps<"/">) {
  const lang = await serverLang();
  const jar = await cookies();
  const flags = parseFnCookie(jar.get(FN_COOKIE)?.value); // E57: the last known set draws the first HTML
  // ADR 0034 section 1.5: large text and high contrast are in the first HTML (no flash), from the `gc-display` cookie
  const displayValue = jar.get(DISPLAY_COOKIE)?.value;
  const display = dataDisplayOf(displayValue);
  const start = parseDisplayCookie(displayValue)?.startScreen ?? "TODAY";
  // Load the dictionary before rendering so the client provider's `use()` rarely suspends. The registry that the client
  // provider reads in the SSR layer is a separate module instance, so it may still suspend once per process.
  await loadDictionary(lang);
  return (
    // suppressHydrationWarning: INTRO_SCRIPT adds `oc-intro` to <html> before hydration (React owns this className and
    // would warn about the extra class; it never rewrites it, so the class survives). One level only, not the children.
    <html lang={lang} className={fontVariables} data-display={display} data-mode={dataModeOf(displayValue)} data-theme={dataThemeOf(displayValue)} suppressHydrationWarning>
      <body>
        <script dangerouslySetInnerHTML={{ __html: INTRO_SCRIPT }} />
        <LangProvider initial={lang}>
          <AuthGate />
          <FunctionsSeed flags={flags} start={start}>
            <AppShell>{children}</AppShell>
          </FunctionsSeed>
        </LangProvider>
      </body>
    </html>
  );
}
