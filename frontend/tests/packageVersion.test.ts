import pkg from "../package.json";
import { expect, it } from "vitest";
import { PACKAGE_VERSION } from "@/lib/packageVersion";

it("the inlined version equals package.json", () => {
  expect(PACKAGE_VERSION).toBe(pkg.version);
});
