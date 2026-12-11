# Garmin HTTP Failure Modes

Every Garmin-facing change names and tests these. Level 1's three must-fix bugs were all on this list.

| Situation | Client (`GarminApiException`) | Core (`GarminSourceException`) | Sync effect |
|---|---|---|---|
| 401 on data call | drop token, re-exchange, retry once | `Unauthorized` if it persists | abort run |
| 401/403 on token endpoint, no key | `Unauthorized` / `NoApiKey` | `Unauthorized` | abort run |
| 403 on a data call (per resource) | `Forbidden` | `Forbidden` | stream fails (PARTIAL) / activity item UNAVAILABLE |
| 404 | `NotFound` | `NotFound` | activity item UNAVAILABLE |
| 429 / 503 | back off (`Retry-After` seconds or HTTP-date), bounded | `RateLimited` when exhausted | abort run |
| Other 4xx/5xx, bad JSON/ZIP/FIT | `HttpStatus` / `InvalidResponse` | `Unavailable` | stream PARTIAL / item attempt++ -> FAILED |
| Connect/read stall | overall deadline (headers AND body) -> `Transport` | `Unavailable` | as above |
| Thread interrupt | `Interrupted`, flag re-set | `Interrupted` | abort run, no error on later streams |

- Per-item failures never block other items: enrichment counts attempts per activity (`detail_*`, `file_*` status).
- Paging advances on the RAW element count and ends on an empty page (Garmin may cap `limit`; adapters drop id-less
  records). A safety cap prevents endless paging.
- `HttpRequest.timeout` covers headers only: always use the client's `sendWithin` deadline.
- Tests: one WireMock or fake test per row that the change touches.
