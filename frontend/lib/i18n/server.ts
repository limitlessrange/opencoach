import { cookies } from "next/headers";
import { LANG_COOKIE, loadDictionary, parseLang, type Dict, type Lang } from "./index";

/** The language of this request (cookie), for server components, page titles and metadata. */
export async function serverLang(): Promise<Lang> {
  return parseLang((await cookies()).get(LANG_COOKIE)?.value);
}

export async function serverT(): Promise<Dict> {
  return loadDictionary(await serverLang());
}

/** `export const generateMetadata = () => titleMeta((t) => t.day.pageTitle)` in a page.tsx (the layout adds " · OpenCoach"). */
export async function titleMeta(pick: (t: Dict) => string): Promise<{ title: string }> {
  return { title: pick(await serverT()) };
}
