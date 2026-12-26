import type { NextConfig } from "next";

// Runtime proxying of /api/* to the backend is done by the Route Handler in
// app/api/[...path]/route.ts, not by rewrites(): rewrites are resolved when
// `next build` runs, so BACKEND_URL would be frozen into the Docker image.
// The handler reads process.env.BACKEND_URL on every request instead.
const nextConfig: NextConfig = {
  // The Docker image runs `node server.js` from the standalone output (the Dockerfile sets NEXT_OUTPUT=standalone).
  // Local `next start` runs do not need the 45 MB copy (and warn about it).
  ...(process.env.NEXT_OUTPUT === "standalone" ? { output: "standalone" as const } : {}),
  // v4 D22: no dev indicator, so dev-server screenshots show only the product.
  devIndicators: false,
  // `next dev` must not write its upgrade instructions into AGENTS.md: a file nobody changed showed up in every diff (#219).
  experimental: { agentUpgrade: false },
  // Old links "/?date=YYYY-MM-DD" are Day details now (ADR 0009 section 8). A well-formed date is redirected by the
  // server at once, without the JS bundle; HomeView still redirects any other value on the client.
  // ADR 0031 section 7: the service worker (public/sw.js, served from the root so it controls the whole origin) is
  // never cached by the browser or a proxy, so a new version reaches every device on the next check.
  async headers() {
    return [{ source: "/sw.js", headers: [{ key: "Cache-Control", value: "no-cache" }] }];
  },
  async redirects() {
    return [
      {
        source: "/",
        has: [{ type: "query" as const, key: "date", value: "(?<date>\\d{4}-\\d{2}-\\d{2})" }],
        destination: "/day?date=:date",
        permanent: false,
      },
    ];
  },
};

export default nextConfig;
