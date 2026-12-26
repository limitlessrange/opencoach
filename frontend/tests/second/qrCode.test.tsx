// ADR 0049 section 3.5: the drawing is black on white with a border of 4 modules in every theme, with the alt text of second.qrAlt.
import { readFileSync } from "node:fs";
import { resolve } from "node:path";
import { render, screen } from "@testing-library/react";
import { describe, expect, it } from "vitest";
import { QrCode } from "@/components/settings/QrCode";
import { dictionaries } from "@/lib/i18n";
import { second } from "./helpers";

const alt = dictionaries.nl.second.qrAlt;

const css = readFileSync(resolve(__dirname, "../../components/settings/own-data.css"), "utf8");
const rule = (selector: string): string => css.split("\n").find((l) => l.startsWith(`${selector} {`)) ?? "";

describe("the styles of the second-step page", () => {
  it("the QR is at least 200 px, never wider than its column, on a white ground that no theme colour touches", () => {
    const qr = rule(".sf-qr");
    expect(qr).toMatch(/min-width: min\(200px, 100%\)/);
    expect(qr).toMatch(/max-width: 100%/);
    expect(qr).toMatch(/background: #fff/);
  });

  it("with large text the recovery codes stand in one column and the key breaks between groups", () => {
    expect(css).toMatch(/\[data-display="large"\] \.sf-codes \{ grid-template-columns: minmax\(0, 1fr\); \}/);
    expect(rule(".sf-key")).toMatch(/flex-wrap: wrap/);
    expect(rule(".sf-group")).toMatch(/white-space: nowrap/);
  });
});

describe("QrCode", () => {
  it("is an image with the alt text, 41 modules plus a border of 4 on each side, a white square under black modules", () => {
    render(<QrCode text={second.setup.otpauthUri} alt={alt} />);
    const svg = screen.getByRole("img", { name: alt });
    expect(svg).toHaveAttribute("viewBox", "0 0 49 49");
    expect(svg.querySelector("rect")).toHaveAttribute("fill", "#fff");
    const path = svg.querySelector("path");
    expect(path).toHaveAttribute("fill", "#000");
    expect(path?.getAttribute("d")).toMatch(/^M\d+ \d+h1v1h-1z/);
  });

  it("stays black on white when the page is dark (no colour of the theme is used)", () => {
    document.documentElement.setAttribute("data-theme", "dark");
    render(<QrCode text={second.setup.otpauthUri} alt={alt} />);
    const svg = screen.getByRole("img", { name: alt });
    expect(svg.querySelector("rect")?.getAttribute("fill")).toBe("#fff");
    expect(svg.querySelector("path")?.getAttribute("fill")).toBe("#000");
    expect(svg.outerHTML).not.toMatch(/var\(|currentColor/);
    document.documentElement.removeAttribute("data-theme");
  });

  it("a link too long for the encoder draws nothing (the key as text is the way in)", () => {
    const { container } = render(<QrCode text={"x".repeat(200)} alt={alt} />);
    expect(container.querySelector("svg")).toBeNull();
  });
});
