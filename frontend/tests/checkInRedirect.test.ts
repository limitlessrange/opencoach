// BL-266: the old /check-in page is gone; the route answers with a redirect to Vandaag (ADR 0028 amendment 2026-12-17).
import { describe, expect, it, vi } from "vitest";

const redirect = vi.hoisted(() =>
  vi.fn((to: string) => {
    throw new Error(`NEXT_REDIRECT:${to}`);
  }),
);
vi.mock("next/navigation", () => ({ redirect }));

import CheckInPage from "@/app/check-in/page";

describe("/check-in", () => {
  it("redirects to Vandaag on the server", () => {
    expect(() => CheckInPage()).toThrow("NEXT_REDIRECT:/");
    expect(redirect).toHaveBeenCalledWith("/");
  });
});
