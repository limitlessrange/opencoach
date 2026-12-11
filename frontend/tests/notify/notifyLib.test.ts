import { describe, expect, it } from "vitest";
import { blockedHelp, envOf, feelWindowOpen, isPaused, labelParts, needsInstall, nextQuietEnd, urlBase64ToUint8Array, whenText, type EnvInput } from "@/lib/notify";

const base: EnvInput = { userAgent: "", hasServiceWorker: true, hasPushManager: true, permission: "default" };
const UA = {
  iphone: "Mozilla/5.0 (iPhone; CPU iPhone OS 18_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.0 Mobile/15E148 Safari/604.1",
  ipad: "Mozilla/5.0 (iPad; CPU OS 18_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.0 Mobile/15E148 Safari/604.1",
  macSafari: "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.0 Safari/605.1.15",
  macChrome: "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0.0.0 Safari/537.36",
  android: "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0.0.0 Mobile Safari/537.36",
  edge: "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0.0.0 Safari/537.36 Edg/130.0.0.0",
  firefox: "Mozilla/5.0 (X11; Linux x86_64; rv:130.0) Gecko/20100101 Firefox/130.0",
};
const words = { homeScreen: "Home Screen", app: "app", unknown: "Device" };

describe("environment detection", () => {
  it.each([
    [UA.iphone, "iPhone", "Safari"],
    [UA.ipad, "iPad", "Safari"],
    [UA.macSafari, "Mac", "Safari"],
    [UA.macChrome, "Mac", "Chrome"],
    [UA.android, "Android", "Chrome"],
    [UA.edge, "Windows", "Edge"],
    [UA.firefox, "Linux", "Firefox"],
  ])("%s", (userAgent, platform, browser) => {
    const e = envOf({ ...base, userAgent });
    expect([e.platform, e.browser]).toEqual([platform, browser]);
  });

  it("an iPad that asks for the desktop site is an iPad (a Mac with a touch screen)", () => {
    expect(envOf({ ...base, userAgent: UA.macSafari, maxTouchPoints: 5 }).platform).toBe("iPad");
  });

  it("the install hint is for iPhone and iPad outside the home screen only", () => {
    expect(needsInstall(envOf({ ...base, userAgent: UA.iphone }))).toBe(true);
    expect(needsInstall(envOf({ ...base, userAgent: UA.iphone, standaloneFlag: true }))).toBe(false);
    expect(needsInstall(envOf({ ...base, userAgent: UA.iphone, displayModeStandalone: true }))).toBe(false);
    expect(needsInstall(envOf({ ...base, userAgent: UA.macSafari }))).toBe(false);
    expect(needsInstall(envOf({ ...base, userAgent: UA.android }))).toBe(false);
  });

  it("push needs the service worker, the Push manager and Notification", () => {
    expect(envOf({ ...base, userAgent: UA.macChrome }).pushSupported).toBe(true);
    expect(envOf({ ...base, userAgent: UA.macChrome, hasPushManager: false }).pushSupported).toBe(false);
    expect(envOf({ ...base, userAgent: UA.macChrome, hasServiceWorker: false }).pushSupported).toBe(false);
    expect(envOf({ ...base, userAgent: UA.macChrome, permission: null }).pushSupported).toBe(false);
  });

  it("blocked help: iOS, Safari on a Mac, any other browser", () => {
    expect(blockedHelp(envOf({ ...base, userAgent: UA.iphone, standaloneFlag: true }))).toBe("ios");
    expect(blockedHelp(envOf({ ...base, userAgent: UA.macSafari }))).toBe("macSafari");
    expect(blockedHelp(envOf({ ...base, userAgent: UA.macChrome }))).toBe("browser");
  });

  it("the label: device and where (home screen on a handheld, app on a computer, else the browser)", () => {
    expect(labelParts(envOf({ ...base, userAgent: UA.iphone, standaloneFlag: true }), words)).toEqual({ device: "iPhone", where: "Home Screen" });
    expect(labelParts(envOf({ ...base, userAgent: UA.macChrome, displayModeStandalone: true }), words)).toEqual({ device: "Mac", where: "app" });
    expect(labelParts(envOf({ ...base, userAgent: UA.macSafari }), words)).toEqual({ device: "Mac", where: "Safari" });
    expect(labelParts(envOf({ ...base, userAgent: "curl/8" }), words)).toEqual({ device: "Device", where: "" });
  });
});

describe("the VAPID key", () => {
  it("converts base64url to bytes (padding and the - _ alphabet)", () => {
    expect([...urlBase64ToUint8Array("BPublicKey_-Test")]).toEqual([...Buffer.from("BPublicKey_-Test", "base64url")]);
    expect([...urlBase64ToUint8Array("AQID")]).toEqual([1, 2, 3]);
    expect([...urlBase64ToUint8Array("AQI")]).toEqual([1, 2]);
  });
});

describe("{when}", () => {
  const now = new Date(2026, 11, 2, 10, 0, 0); // Wednesday
  it("today is the time, tomorrow adds the word, later is the weekday, day and month", () => {
    expect(whenText(new Date(2026, 11, 2, 21, 30), now, "nl", "nl-NL")).toBe("21:30");
    expect(whenText(new Date(2026, 11, 3, 7, 0), now, "nl", "nl-NL")).toBe("morgen 07:00");
    expect(whenText(new Date(2026, 11, 3, 7, 0), now, "en", "en-GB")).toBe("tomorrow 07:00");
    expect(whenText(new Date(2026, 11, 9, 10, 0), now, "nl", "nl-NL")).toBe("woensdag 9 december");
  });

  it("the next end of quiet hours is today while it is ahead, else tomorrow", () => {
    expect(nextQuietEnd("11:00", now)).toEqual(new Date(2026, 11, 2, 11, 0));
    expect(nextQuietEnd("07:00", now)).toEqual(new Date(2026, 11, 3, 7, 0));
    expect(nextQuietEnd("10:00", now)).toEqual(new Date(2026, 11, 3, 10, 0));
  });

  it("paused only while the instant is ahead", () => {
    expect(isPaused(null, now)).toBe(false);
    expect(isPaused("2026-12-03T07:00:00", now)).toBe(true);
    expect(isPaused("2026-12-02T09:00:00", now)).toBe(false);
  });
});

describe("the feel window", () => {
  it("is open through the workout's local date + 7 days and shut after", () => {
    expect(feelWindowOpen("2026-11-25", "2026-12-02")).toBe(true);
    expect(feelWindowOpen("2026-11-24", "2026-12-02")).toBe(false);
    expect(feelWindowOpen("2026-12-02", "2026-12-02")).toBe(true);
  });
});
