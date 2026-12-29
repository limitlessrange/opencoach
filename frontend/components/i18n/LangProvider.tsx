"use client";

import { useRouter } from "next/navigation";
import { createContext, Fragment, Suspense, use, useCallback, useContext, useMemo, useState, type ReactNode } from "react";
import { dictionaries, dictionaryFor, getLang, LANG_COOKIE, loadDictionary, setActiveLang, type Dict, type Lang } from "@/lib/i18n";

interface LangContext {
  lang: Lang;
  setLang: (lang: Lang) => void;
}

const Ctx = createContext<LangContext | null>(null);

/**
 * Holds the language for the client tree. The server layout passes the cookie's language, so server and first client
 * render agree. Switching saves the cookie, re-keys the tree (everything re-renders in the new language) and refreshes
 * the server components (page titles).
 */
export function LangProvider({ initial, children }: { initial: Lang; children: ReactNode }) {
  // Only the active language's dictionary is in the first-load JS; the provider waits for it (SSR HTML stays visible).
  return (
    <Suspense fallback={null}>
      <LangProviderInner initial={initial}>{children}</LangProviderInner>
    </Suspense>
  );
}

// The promise a render once waited for, kept beside the dictionary: a render that used it goes on using it, also after it resolved
// (React then answers at once). A language that was loaded already never gets one, so it never suspends.
const waited: Partial<Record<Lang, Promise<Dict>>> = {};

function LangProviderInner({ initial, children }: { initial: Lang; children: ReactNode }) {
  const router = useRouter();
  const [lang, setLangState] = useState<Lang>(initial);
  if (!dictionaries[lang]) waited[lang] ??= loadDictionary(lang);
  const loading = waited[lang];
  if (loading) use(loading);
  setActiveLang(lang);

  const setLang = useCallback(
    (next: Lang) => {
      // The other language is loaded first, so the re-keyed tree never renders without its dictionary.
      void loadDictionary(next).then(() => {
        document.cookie = `${LANG_COOKIE}=${next}; path=/; max-age=31536000; samesite=lax`;
        setActiveLang(next);
        document.documentElement.lang = next;
        setLangState(next);
        router.refresh();
      });
    },
    [router],
  );
  const value = useMemo(() => ({ lang, setLang }), [lang, setLang]);
  return (
    <Ctx.Provider value={value}>
      <Fragment key={lang}>{children}</Fragment>
    </Ctx.Provider>
  );
}

/** The active language and its setter. Without a provider (unit tests) it reads the module's active language. */
export function useLang(): LangContext {
  const ctx = useContext(Ctx);
  return ctx ?? { lang: getLang(), setLang: setActiveLang };
}

/** The dictionary of the active language. */
export function useT(): Dict {
  return dictionaryFor(useLang().lang);
}
