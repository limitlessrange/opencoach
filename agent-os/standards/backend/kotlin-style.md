# Kotlin Style

- Constructor injection; `private val` dependencies; no field injection, no `lateinit` in production code.
- Immutable `data class`es; state transitions return copies (`state.covering(range, now)`).
- Nullable = "Garmin did not report it". Never `!!`; use `checkNotNull` with a message for real invariants.
- Errors: sealed exception hierarchies at module edges (`GarminApiException` in the client,
  `GarminSourceException` at the core port). Translate at the adapter, never leak client exceptions into core.
- `allWarningsAsErrors = true`. Fix warnings, don't suppress them.
- KDoc explains *why*, not what. No commented-out code.
- Small functions; a `when` over a sealed type/enum beats a class hierarchy for simple dispatch.
