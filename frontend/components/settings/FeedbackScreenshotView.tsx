"use client";

import { useEffect, useState } from "react";
import { useT } from "@/components/i18n/LangProvider";
import { getFeedbackScreenshot } from "@/lib/api";
import "./coach-settings.css";
import "./feedback.css";

type View = { state: "loading" } | { state: "image"; url: string } | { state: "gone" } | { state: "adminOnly" } | { state: "failed" };

/**
 * ADR 0032 section 9: the admin's screenshot page. The image is fetched as a blob from the same origin (so the
 * SameSite=Strict session cookie goes along even when the link was opened from github.com) and shown at most the content
 * width. 404 -> gone, 403 -> admin only, 401 -> the login redirect inside `apiFetch` (nothing more is drawn here).
 */
export function FeedbackScreenshotView({ userId, id }: { userId: string; id: string }) {
  const { feedback, day } = useT();
  const v = feedback.viewWords;
  const [view, setView] = useState<View>({ state: "loading" });

  const valid = /^[1-9][0-9]{0,17}$/.test(userId) && /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/.test(id);

  useEffect(() => {
    if (!valid) return; // ADR 0032 section 11.4: an invalid link is the gone state, no request
    let live = true;
    let url: string | null = null;
    void getFeedbackScreenshot(userId, id).then((r) => {
      if (!live) return;
      if (typeof r !== "number") {
        url = URL.createObjectURL(r);
        setView({ state: "image", url });
      } else if (r === 404) setView({ state: "gone" });
      else if (r === 403) setView({ state: "adminOnly" });
      else setView({ state: r === 401 ? "loading" : "failed" });
    });
    return () => {
      live = false;
      if (url) URL.revokeObjectURL(url);
    };
  }, [userId, id, valid]);

  if (!valid) return <p className="cs-hint" role="status">{v["feedback.view.gone"]}</p>;
  if (view.state === "loading") return <div className="ui-skel fb-skel" aria-busy="true" />;
  if (view.state === "image") {
    return (
      <div className="fb-view">
        {/* eslint-disable-next-line @next/next/no-img-element -- an in-memory blob URL, never a network image */}
        <img src={view.url} alt={v["feedback.view.alt"]} />
      </div>
    );
  }
  return (
    <p className="cs-hint" role="status">
      {view.state === "gone" ? v["feedback.view.gone"] : view.state === "adminOnly" ? v["feedback.view.adminOnly"] : day.errors.unreachable}
    </p>
  );
}
