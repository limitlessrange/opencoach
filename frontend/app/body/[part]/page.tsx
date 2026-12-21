import { SpotView } from "@/components/status/SpotView";

/** The spot page (design v3 §3 "Spot"): healing detail of one body part, from Today's healing line. */
export default async function SpotPage({ params }: { params: Promise<{ part: string }> }) {
  const { part } = await params;
  return <SpotView part={decodeURIComponent(part)} />;
}
