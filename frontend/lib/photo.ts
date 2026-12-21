// ADR 0029 section 6 (web): a photo is downscaled in a canvas to at most 1280 px on the long edge, exported as JPEG at
// about 0.8 quality and sent as base64 without the data-URL prefix. The pure parts (size math, body shape) are here and
// unit-tested; `readPhoto` is the browser part (jsdom has no canvas).

export const MAX_EDGE = 1280;
export const JPEG_QUALITY = 0.8;
export const PHOTO_MIME = "image/jpeg";

/** The `photo` member of POST /api/food/estimate and POST /api/coach/messages (ADR 0029 section 5). */
export interface PhotoBody {
  mimeType: "image/jpeg" | "image/png";
  data: string;
}

/** The word key of a photo that cannot be used (`photo.invalid`). */
export class PhotoInvalidError extends Error {
  constructor(message = "photo.invalid") {
    super(message);
    this.name = "PhotoInvalidError";
  }
}

/** The size after scaling so the long edge is at most `max`; never enlarges, never below 1 px. */
export function fitSize(width: number, height: number, max = MAX_EDGE): { width: number; height: number } {
  if (!(width > 0) || !(height > 0)) throw new PhotoInvalidError();
  const long = Math.max(width, height);
  if (long <= max) return { width: Math.round(width), height: Math.round(height) };
  const scale = max / long;
  return { width: Math.max(1, Math.round(width * scale)), height: Math.max(1, Math.round(height * scale)) };
}

/** "data:image/jpeg;base64,AAAA" -> "AAAA". Anything that is not a base64 data URL is invalid. */
export function stripDataUrl(dataUrl: string): string {
  const i = dataUrl.indexOf(";base64,");
  if (!dataUrl.startsWith("data:") || i < 0 || i + 8 >= dataUrl.length) throw new PhotoInvalidError();
  return dataUrl.slice(i + 8);
}

export const photoBody = (data: string): PhotoBody => ({ mimeType: PHOTO_MIME, data });

export const isImageFile = (file: { type: string }): boolean => file.type.startsWith("image/");

function loadImage(file: File): Promise<{ source: CanvasImageSource; width: number; height: number; release: () => void }> {
  if (typeof createImageBitmap === "function") {
    return createImageBitmap(file).then((b) => ({ source: b, width: b.width, height: b.height, release: () => b.close() }));
  }
  return new Promise((resolve, reject) => {
    const url = URL.createObjectURL(file);
    const img = new Image();
    img.onload = () => resolve({ source: img, width: img.naturalWidth, height: img.naturalHeight, release: () => URL.revokeObjectURL(url) });
    img.onerror = () => {
      URL.revokeObjectURL(url);
      reject(new PhotoInvalidError());
    };
    img.src = url;
  });
}

/** Reads a picked file into the request body. Rejects with {@link PhotoInvalidError} for a non-image or any failure. */
export async function readPhoto(file: File): Promise<PhotoBody> {
  if (!isImageFile(file)) throw new PhotoInvalidError();
  try {
    const image = await loadImage(file);
    try {
      const size = fitSize(image.width, image.height);
      const canvas = document.createElement("canvas");
      canvas.width = size.width;
      canvas.height = size.height;
      const ctx = canvas.getContext("2d");
      if (!ctx) throw new PhotoInvalidError();
      ctx.drawImage(image.source, 0, 0, size.width, size.height);
      return photoBody(stripDataUrl(canvas.toDataURL(PHOTO_MIME, JPEG_QUALITY)));
    } finally {
      image.release();
    }
  } catch {
    throw new PhotoInvalidError();
  }
}
