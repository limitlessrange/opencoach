// jsdom has no layout: a ResizeObserver that reports one width for whatever is observed (the flow's content box).
import { vi } from "vitest";

export function stubWidth(width: number): void {
  vi.stubGlobal(
    "ResizeObserver",
    class {
      constructor(private cb: (entries: { contentRect: { width: number } }[]) => void) {}
      observe() {
        this.cb([{ contentRect: { width } }]);
      }
      unobserve() {}
      disconnect() {}
    },
  );
}
