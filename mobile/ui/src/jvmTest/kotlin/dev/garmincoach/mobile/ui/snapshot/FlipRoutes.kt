package dev.garmincoach.mobile.ui.snapshot

/**
 * Fixture routes that change once a named request was answered: [before] until the fixture client reads [trigger] (a write such as
 * `"PUT /api/weight/manual/2026-12-05"`), [after] from then on. For a server whose answers change under the app (o3-fixes-2 A7: a 409
 * `GARMIN_CONNECTED`, after which the re-read finds a Garmin connected). One instance per rendered screen: it flips once.
 */
internal class FlipRoutes(
    private val before: Map<String, String>,
    private val after: Map<String, String>,
    private val trigger: String,
) : AbstractMap<String, String>() {
    @Volatile private var flipped = false
    private val current: Map<String, String> get() = if (flipped) after else before

    override val entries: Set<Map.Entry<String, String>> get() = current.entries

    override fun get(key: String): String? {
        val answer = current[key]
        if (key == trigger) flipped = true
        return answer
    }

    override fun containsKey(key: String): Boolean = current.containsKey(key)
}
