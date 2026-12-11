import type { MetadataRoute } from "next";

/** v4 D22: installable web app (the OpenCoach mark icon: app/icon.svg and the 180 px apple-icon; standalone, the light `bg` token as theme and background; a manifest has no mode). */
export default function manifest(): MetadataRoute.Manifest {
  return {
    name: "OpenCoach",
    short_name: "OpenCoach",
    start_url: "/?launch=1", // ADR 0034 section 1.3: the root page redirects to Energie on a launch when that is the start screen
    display: "standalone",
    background_color: "#F2F5F8",
    theme_color: "#F2F5F8",
    icons: [
      { src: "/icon.svg", sizes: "any", type: "image/svg+xml" },
      { src: "/apple-icon", sizes: "180x180", type: "image/png" },
    ],
  };
}
