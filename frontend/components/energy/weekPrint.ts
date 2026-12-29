/**
 * The paper of "Terugkijken" (design 4, ADR 0034 section 23.7): A4 upright, black on white whatever the theme or the text size of the screen, the menu and
 * the header gone, the sheet's own white edge. Rendered as `<style media="print">` by the page itself, so that it exists only while the page is on show:
 * a global style sheet stays loaded after client navigation, and `@page { margin: 0 }` would then print every other page without an edge.
 *
 * `@page` has margin 0 because with a margin the browser prints the title and the address of the page there, and that is the address of the person's
 * own server; the sheet draws its own edge (11, 14 and 10 mm) inside the page. The selector `html:root:root:root:root:root` is stronger than every
 * palette of "Grote letters" and of dark mode (`globals.css`), which are at most (0,4,1).
 */
export const PRINT_CSS = `
@page { size: A4 portrait; margin: 0; }
html:root:root:root:root:root { --bg: rgb(255 255 255); --surface: rgb(255 255 255); --surface2: rgb(255 255 255); --ink: rgb(0 0 0); --ink2: rgb(51 51 51); --ink3: rgb(51 51 51); --hair: rgb(181 181 181); --edge: rgb(122 122 122); --bb: rgb(0 0 0);
  --en-text: 10pt; --en-small: 9pt; --en-head: 13pt; --gl: 0.72px; --sp-2: 5px; --sp-3: 8px; --sp-4: 9px; color-scheme: light; }
html { font-size: 16px !important; } /* the sheet is always the wide form: its rem is the paper's, not the browser's text size */
html, body { background: rgb(255 255 255) !important; color: rgb(0 0 0); height: auto; min-height: 0; }
.ui-nav, .ui-head { display: none !important; }
.ui-shell, .ui-content, .ew-main { display: block !important; }
.ui-shell { min-height: 0; }
.ui-content { padding: 0 !important; max-width: none; }
.ew-main { max-width: none; padding: 11mm 14mm 10mm; box-decoration-break: clone; -webkit-box-decoration-break: clone; }
.ew-main .ed-panel { padding: 0; border-radius: 0; }
`;
