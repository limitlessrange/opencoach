import { ImageResponse } from "next/og";

/** The apple-touch-icon: the OpenCoach mark in volt on the dark `bg` (same drawing and padding as app/icon.svg). Generated at build time. */
export const size = { width: 180, height: 180 };
export const contentType = "image/png";

export default function AppleIcon() {
  return new ImageResponse(
    (
      <div style={{ width: "100%", height: "100%", display: "flex", alignItems: "center", justifyContent: "center", background: "#0B0E14" }}>
        <svg width="110" height="110" viewBox="0 0 100 100" fill="#CBFF33">
          <path d="M64 2L40 26A26 26 0 1 0 74.85 57.65L97.65 34.85A50 50 0 1 1 64 2Z" />
          <path d="M78.02 0H100V20.48L76 44.48V21H57.02Z" />
        </svg>
      </div>
    ),
    size,
  );
}
