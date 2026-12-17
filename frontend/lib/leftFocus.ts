/**
 * Called from an element's blur handler: runs `left` only when the person really left it. A blur with `relatedTarget === null` is
 * also a tap on plain text (focus goes to the body), a window blur (the element stays `document.activeElement`: the person comes
 * back to it) and the element's own removal. Judged once the blur has settled: gone from the document or still the active
 * element = not left.
 */
export function ifLeft(el: HTMLElement, left: () => void): void {
  queueMicrotask(() => {
    if (el.isConnected && document.activeElement !== el) left();
  });
}
