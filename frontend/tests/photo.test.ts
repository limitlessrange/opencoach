import { describe, expect, it, vi } from "vitest";
import { dictionaries } from "@/lib/i18n";
import { fitSize, isImageFile, MAX_EDGE, photoBody, PhotoInvalidError, readPhoto, stripDataUrl } from "@/lib/photo";

describe("photo size math (ADR 0029 section 6: long edge at most 1280 px)", () => {
  it("scales the long edge down to 1280 and keeps the ratio", () => {
    expect(fitSize(4032, 3024)).toEqual({ width: 1280, height: 960 });
    expect(fitSize(3024, 4032)).toEqual({ width: 960, height: 1280 });
    expect(fitSize(2560, 2560)).toEqual({ width: 1280, height: 1280 });
  });
  it("never enlarges a small photo", () => {
    expect(fitSize(800, 600)).toEqual({ width: 800, height: 600 });
    expect(fitSize(MAX_EDGE, 100)).toEqual({ width: 1280, height: 100 });
  });
  it("never produces a zero side for an extreme ratio", () => {
    expect(fitSize(12800, 2)).toEqual({ width: 1280, height: 1 });
  });
  it("an empty image is invalid", () => {
    expect(() => fitSize(0, 100)).toThrow(PhotoInvalidError);
  });
});

describe("photo body shape", () => {
  it("is {mimeType: image/jpeg, data} with the base64 only, no data-URL prefix", () => {
    expect(stripDataUrl("data:image/jpeg;base64,QUJD")).toBe("QUJD");
    expect(photoBody("QUJD")).toEqual({ mimeType: "image/jpeg", data: "QUJD" });
  });
  it("a string that is not a base64 data URL is invalid", () => {
    expect(() => stripDataUrl("data:,")).toThrow(PhotoInvalidError);
    expect(() => stripDataUrl("hello")).toThrow(PhotoInvalidError);
    expect(() => stripDataUrl("data:image/jpeg;base64,")).toThrow(PhotoInvalidError);
  });
});

describe("reading a picked file", () => {
  it("a non-image is rejected with photo.invalid before anything is decoded", async () => {
    expect(isImageFile({ type: "application/pdf" })).toBe(false);
    await expect(readPhoto(new File(["x"], "a.pdf", { type: "application/pdf" }))).rejects.toBeInstanceOf(PhotoInvalidError);
    expect(dictionaries.nl.photo.words["photo.invalid"]).toBe("Deze foto kan ik niet lezen. Probeer een andere.");
  });
  it("an image that cannot be decoded is rejected the same way", async () => {
    vi.stubGlobal("createImageBitmap", () => Promise.reject(new Error("undecodable")));
    try {
      await expect(readPhoto(new File(["x"], "a.jpg", { type: "image/jpeg" }))).rejects.toBeInstanceOf(PhotoInvalidError);
    } finally {
      vi.unstubAllGlobals();
    }
  });
  it("a decoded image with no canvas context is rejected the same way (jsdom has no canvas)", async () => {
    vi.stubGlobal("createImageBitmap", () => Promise.resolve({ width: 100, height: 100, close: () => undefined }));
    try {
      await expect(readPhoto(new File(["x"], "a.jpg", { type: "image/jpeg" }))).rejects.toBeInstanceOf(PhotoInvalidError);
    } finally {
      vi.unstubAllGlobals();
    }
  });
});
