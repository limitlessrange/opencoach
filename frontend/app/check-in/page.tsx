import { redirect } from "next/navigation";

/** The old check-in page is retired (ADR 0028 amendment 2026-12-17, BL-266): the check-in lives on Vandaag. Old links land there. */
export default function CheckInPage() {
  redirect("/");
}
