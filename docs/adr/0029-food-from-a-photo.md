# ADR 0029: Food from a photo

Status: accepted (lead/architect, 2026-12-01)

## Context
The user, after a meal (2026-12-01), had no barcodes, only photos, and asked whether the coach could recognise roughly
what was made: a whole dish, or which product it was from a photo of a jar. Food logging today (ADR 0022) has Gepland, Zoeken (Open Food Facts + barcode),
Beschrijven (the person's own model estimates from text) and Snel. The `LanguageModel` port is text only; the `/api`
filter accepts JSON bodies only (ADR 0002 §6), and that stays.

## Decision

### 1. One photo estimate, two doors
- **Eten › Toevoegen › Beschrijven** gets a photo button (camera or library) next to the text field: a photo, a text,
  or both, then "Schat in". The result is the same confirm-and-edit list as a describe estimate (ADR 0022: nothing is
  saved until the person confirms).
- **Coach** composer gets a photo button: a photo with or without text is one chat turn; the coach answers like for a
  described meal (ADR 0025 A14.2: a FOOD_LOG card in that turn, macros required) and asks one question only when it
  cannot tell (portion, what is in the jar).
- Both use the same recognition rules (§3).

### 2. The model port takes images (provider-neutral)
`ModelMessage.User(text: String, images: List<ModelImage> = emptyList())`, `ModelImage(mimeType: String, bytes:
ByteArray)` (JPEG or PNG). The Gemini adapter sends them as inline image parts; an adapter that cannot take images
fails the call with a typed `ModelException` (`IMAGES_UNSUPPORTED`) → 422 `PHOTO_UNSUPPORTED`. The backup model (R39)
is used only when it takes images too. Images are never logged (the adapter's request logging redacts them).

### 3. What the model does with a photo
- **A dish or a plate:** name the dish and its main components, estimate the portion from the plate, cutlery and
  packaging, give items with amount, unit, kcal, protein, carbs, fat (validated by `NutritionValidator`, ADR 0022), and
  say in one short clause what it assumed ("ongeveer 1 bord, ~450 g").
- **A packaged product (jar, pack, bottle):** read brand and product name from the label (and a barcode if one is
  readable), look it up in Open Food Facts (the existing product search; barcode first, else "brand name"), and when
  one result clearly fits, the item is that product with its per-100 g nutrition and the amount the person says or a
  usual portion (pindakaas: 1 boterham = ~15 g) — marked as such so the person adjusts it. No clear match → the
  model's own estimate, said as an estimate.
- When neither the photo nor the text says how much, the estimate uses one usual portion and says so; it never asks
  more than once.

### 4. Privacy
The photo goes only to the person's own model provider for that one call (as the describe text does), is never stored
(not in the database, not in logs, not in the chat history) and is never sent to Open Food Facts (only the brand and
product text or the barcode is, as with search). The chat history keeps a text marker instead of the photo
(`[foto]` / `[photo]` + the person's text), so later turns know a photo was sent but cannot see it again.

### 5. REST
- `POST /api/food/estimate {text (0..500), language, photo?: {mimeType: "image/jpeg"|"image/png", data: base64}}`:
  `text` may be empty only when `photo` is present (else 400 `TEXT_TOO_SHORT` as before). Response as ADR 0022 plus an
  optional `product: {code, name, brand}|null` per item when it came from Open Food Facts, and `assumption:
  string|null` (the model's one clause, ≤ 160 chars). Errors as ADR 0022, plus 400 `PHOTO_INVALID` (not JPEG/PNG,
  undecodable, larger than 1.5 MB decoded or 2048 px on the long edge), 422 `PHOTO_UNSUPPORTED`. A photo estimate
  counts toward the daily estimate limit like a text one.
- `POST /api/coach/messages {text (0..2000), photo?}` (same `photo` shape and checks): `text` may be empty only with a
  photo. The stored user message text is `[foto] <text>` / `[photo] <text>`; its response DTO gains `photo: boolean`
  so clients can show a small "foto" marker instead of an image.
- Request body limit for these two routes: 2.5 MB (other routes keep theirs). The JSON filter is unchanged.

### 6. Clients
- The app (SwiftUI shell + Compose): camera (`UIImagePickerController`/`PhotosPicker` via the Swift bridge, like the
  barcode scanner) and the photo library; HEIC is converted on the device; every photo is downscaled to ≤ 1280 px on
  the long edge, JPEG quality ~0.8, before it is sent. Camera permission text in Info.plist.
- The web: `<input type="file" accept="image/*" capture="environment">`, downscaled in a canvas to the same size, JPEG.
- A photo is shown as a small thumbnail in the composer before sending, removable; never kept after the request.
- Words (both clients; NL / EN):

| key | NL | EN |
|---|---|---|
| photo.add | Foto | Photo |
| photo.take | Maak een foto | Take a photo |
| photo.pick | Kies een foto | Choose a photo |
| photo.remove | Foto weghalen | Remove photo |
| photo.preparing | Foto voorbereiden… | Preparing photo… |
| photo.privacy | Je foto gaat naar {provider} om te schatten en wordt niet bewaard. | Your photo goes to {provider} for the estimate and is not kept. |
| photo.marker | foto | photo |
| photo.invalid | Deze foto kan ik niet lezen. Probeer een andere. | I can't read this photo. Try another one. |
| photo.unsupported | Je taalmodel kan geen foto's lezen. Beschrijf het in tekst. | Your language model can't read photos. Describe it in text. |
| estimate.fromProduct | uit Open Food Facts | from Open Food Facts |

## Consequences
- The person can log a dish or a jar from a photo, in Eten and in the Coach.
- One more model input type behind the neutral port; a text-only provider keeps working (photo gives 422).
- No photo storage, so no retention or deletion work.

## Rulings
- **P1 (lead, 2026-12-01, hand-backs accepted):** (a) the port gets `LanguageModel.acceptsImages` (default false) so the
  resilient model can skip an image-less backup before a call; the OpenAI-compatible adapter takes images when its base
  URL host is in `garmincoach.coach.image-hosts` (default `generativelanguage.googleapis.com`); other hosts → 422
  (amended by P4: per model on Perplexity).
  (b) The estimate stays one structured call: the photo schema returns a product hint `{barcode, brand, name}` that the
  service resolves in Open Food Facts (barcode first, else "brand name"; a clear fit = every read word in brand+name and
  the results' kcal within 10 %); OFF trouble never fails the estimate. The coach gets a read-only
  `search_food_products {query}` tool for the same lookup. (c) The body limit is its own filter for the two routes
  (2.5 MB, declared or chunked), answering 400 `PHOTO_INVALID`; the ADR 0002 filter is untouched. (d) `photo` on a
  message is derived from the stored `[foto] `/`[photo] ` marker (no schema change). (e) A short text without a photo
  keeps the existing `INVALID_PARAMETER` code (not `TEXT_TOO_SHORT`). (f) The estimate response always carries
  `assumption` and every item `product` (null when not applicable). (g) A confirmed product item is saved like any
  confirmed estimate item (`source: ESTIMATE`); no product code on food entries for now.
- **P2 (lead, 2026-12-01, review rulings):** (a) the photo check never touches disk (ImageIO's file cache is not used;
  in-memory stream) and decodes subsampled. (b) Product lookups per estimate: at most 3 hints, stop at the first OFF
  outage or rate limit, ≤ 10 s in total; a barcode must pass its check digit, and with a read brand/name its result
  must fit, else the brand/name search is used. (c) `search_food_products` is offered only in a turn that carries a
  photo, at most 3 calls per turn, and its query must be a barcode or a short product text; residual risk accepted: a
  manipulated model could still put up to 80 characters of product-like text in such a query. (d) "That one call" in
  §4 means that one chat turn or estimate: within a turn the photo goes with each model round. (e) A hand-typed
  leading "[foto] " in the person's own message also reads as a photo message (own data only; accepted). (f) The web's
  `/api` proxy streams bodies without a limit of its own; the home server's reverse proxy must allow ≥ 2.5 MB bodies on
  `/api` (check when deploying).
- **P3 (architect, 2026-12-03, backlog B9; the reading recorded with ADR 0022 F17.3 and F26):** §4 "never stored" and
  §6 "never kept after the request" cover the device too. The photo is never written to device storage by any
  client: not by the unsent-input draft that now survives a process kill (ADR 0022 F26 stores the describe text and its
  date only), not as a file, a cache entry, base64 or a path. In memory it lives only until its estimate request is
  answered (F17.6). After a process kill an attached photo is gone and the person picks it again; the kept text is
  there. A test in each client asserts that the stored draft record holds no photo after a photo estimate.
- **P4 (lead, 2026-12-15; the Perplexity tester got "Je taalmodel kan geen foto's lezen" with every model, Flash too):**
  amends P1 (a) and ADR 0021 R48.4. Whether photos are taken is decided per model, not per host alone: every model of
  an `image-hosts` host, and on `api.perplexity.ai` the `google/gemini-` models. Perplexity's chat-completions reference
  (read 2026-12-15) lists `image_url` parts for user messages; it does not say that `url` may be a data URL, nor which
  models read images. Gemini models do on Google's endpoint; `perplexity/glm-5.3-flash` is not known to, so as a backup
  it is skipped for a call with a photo (R39) and as the main model it keeps the 422, also with a Gemini backup (the
  main model decides, R39). A refusal by Perplexity (400) answers `ESTIMATE_FAILED` on the estimate and `COACH_FAILED` in
  the chat, the existing general failures, and logs its status; text without a photo keeps working. No real call made
  yet: BL-071 closes this. If Perplexity refuses data URLs, this ruling is withdrawn.

## Verification
Backend: port and Gemini adapter (WireMock: inline image part, redacted logging), the estimate and chat endpoints
(photo validation, size limits, empty text with a photo, the `[foto]` marker, no photo in history or logs), the
product path (fake model names "Calvé Pindakaas" → fixture OFF search → product item), cross-user isolation unchanged.
Clients: picker → downscale → request body shape, the thumbnail, error words, snapshots; a real run on the user's
iPhone with a dish and a jar.
