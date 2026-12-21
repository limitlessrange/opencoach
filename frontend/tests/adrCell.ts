// ADR word tables write a no-break space (and any other invisible character) as the six-character escape
// backslash-u plus four hex digits, never typed (ADR 0033 E46). tools/words.mjs passes the escape through into the
// generated TS source, where it is a real character once compiled; a parity test decodes the ADR cell the same way
// before it compares.
export function decodeAdrCell(cell: string): string {
  return cell.replace(/\\u([0-9A-Fa-f]{4})/g, (_, hex: string) => String.fromCharCode(parseInt(hex, 16)));
}
