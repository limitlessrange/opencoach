import { PACKAGE_VERSION } from "./packageVersion";

/** ADR 0032 section 2: the build SHA (first 7 characters, set at image build) else the package version. */
export function appVersion(): string {
  const sha = process.env.NEXT_PUBLIC_BUILD_SHA?.trim().slice(0, 7);
  return sha ? sha : PACKAGE_VERSION;
}
