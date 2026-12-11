import { cookies } from "next/headers";
import { redirect } from "next/navigation";
import { Suspense } from "react";
import { TodayLoading, TodayView } from "@/components/status/TodayView";
import { DISPLAY_COOKIE, launchRedirect } from "@/lib/displayCookie";

export default async function Today({ searchParams }: { searchParams: Promise<{ launch?: string | string[] }> }) {
  // ADR 0034 section 1.3: the installed app opens `/?launch=1`; with the start screen Energie that is `/energie`, decided here
  // on the server (no flash of Vandaag). The Vandaag tab is `/` without `launch`, so it always shows Vandaag.
  const to = launchRedirect((await searchParams).launch, (await cookies()).get(DISPLAY_COOKIE)?.value);
  if (to) redirect(to);
  return (
    // useSearchParams (the old "/?date=" redirect) needs a Suspense boundary so the shell can be prerendered. The
    // fallback reserves the verdict and the answers at their final size, so the first read doesn't jump.
    <Suspense fallback={<TodayLoading />}>
      <TodayView />
    </Suspense>
  );
}
