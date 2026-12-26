"use client";

import { useEffect, useRef, useState } from "react";
import { useT } from "@/components/i18n/LangProvider";
import { PhotoInvalidError, readPhoto, type PhotoBody } from "@/lib/photo";
import { CameraIcon } from "./CameraIcon";
import "./photo.css";

/** The thumbnail source: the already downscaled JPEG, shown from memory; nothing is stored. */
export const previewSrc = (photo: PhotoBody) => `data:${photo.mimeType};base64,${photo.data}`;

/**
 * ADR 0029 section 6: the photo button with its file input (camera on a phone) and, once a photo is attached, a small
 * removable thumbnail. Plain role (D71) in the chat's composer; `outlined` = Secondary with the camera, where it stands
 * alone in a form and would read as a heading (#313). The parent owns the photo; `onError` gets the word key to show.
 */
export function PhotoAttach({
  outlined = false,
  photo,
  onPhoto,
  onInvalid,
  disabled = false,
  onPreparing,
  pickRequest = false,
  onPickRequested,
}: {
  outlined?: boolean;
  /** ADR 0022 F17.4: true asks for the picture at once (the file input opens, with `capture` on a phone); once. */
  pickRequest?: boolean;
  onPickRequested?: () => void;
  photo: PhotoBody | null;
  onPhoto: (photo: PhotoBody | null) => void;
  onInvalid: () => void;
  disabled?: boolean;
  /** True from the pick until the downscaled photo is in (the parent holds its submit meanwhile). */
  onPreparing?: (preparing: boolean) => void;
}) {
  const t = useT();
  const input = useRef<HTMLInputElement>(null);
  const word = t.photo.words;
  const [preparing, setPreparing] = useState(false);
  const asked = useRef(false);
  useEffect(() => {
    if (!pickRequest) {
      asked.current = false;
      return;
    }
    if (asked.current) return;
    asked.current = true;
    try {
      input.current?.click(); // a browser may refuse it (no user activation): then the Foto button below is the path
    } catch {
      /* nothing opened; nothing is waiting on it */
    }
    onPickRequested?.();
  }, [pickRequest, onPickRequested]);

  async function picked(file: File | undefined) {
    if (!file) return;
    setPreparing(true);
    onPreparing?.(true);
    try {
      onPhoto(await readPhoto(file));
    } catch (e) {
      if (!(e instanceof PhotoInvalidError)) console.error(e);
      onInvalid();
    } finally {
      setPreparing(false);
      onPreparing?.(false);
    }
  }

  return (
    <span className="ph-attach">
      <input
        ref={input}
        type="file"
        accept="image/*"
        capture="environment"
        className="ph-input"
        data-testid="photo-input"
        tabIndex={-1}
        aria-hidden="true"
        onChange={(e) => {
          const file = e.target.files?.[0];
          e.target.value = ""; // the same photo can be picked again
          void picked(file);
        }}
      />
      <button type="button" className={`${outlined ? "wk-outline" : "wk-textbtn"} ph-btn`} disabled={disabled || preparing} onClick={() => input.current?.click()}>
        {outlined && <CameraIcon />}
        {word["photo.add"]}
      </button>
      {preparing && (
        <span className="ph-preparing" role="status">
          {word["photo.preparing"]}
        </span>
      )}
      {photo && !preparing && (
        <span className="ph-thumb">
          {/* eslint-disable-next-line @next/next/no-img-element -- an in-memory data URL, never a network image */}
          <img src={previewSrc(photo)} alt="" />
          <button type="button" className="ph-remove" aria-label={word["photo.remove"]} disabled={disabled} onClick={() => onPhoto(null)}>
            <svg viewBox="0 0 12 12" aria-hidden="true">
              <path d="M2 2l8 8M10 2l-8 8" stroke="currentColor" strokeWidth="1.6" strokeLinecap="round" fill="none" />
            </svg>
          </button>
        </span>
      )}
    </span>
  );
}
