package dev.opencoach.app.settings

import org.springframework.boot.context.properties.ConfigurationProperties
import java.math.BigDecimal
import java.time.Duration

/**
 * `garmincoach.coach.*` (ADR 0021 section 1, R16.2): the language model configuration of the OWNER only (the user with
 * the lowest id); every other user links their own model through `PUT /api/coach/connection`. [provider] `none` (the
 * default) means the owner links one in the UI too; `fake` is the stub stack's model; `openai-compatible` needs [baseUrl]
 * and [model]. [apiKey] is env `OPENCOACH_COACH_APIKEY` and never leaves this process except as a Bearer header to
 * [baseUrl]. [timeout] bounds one model call and is also read by the planner (stale GENERATING plans).
 */
@ConfigurationProperties("garmincoach.coach")
data class CoachProperties(
    val provider: String = "none",
    val baseUrl: String? = null,
    val model: String? = null,
    val providerName: String? = null,
    /** ADR 0021 R39: the owner's optional backup model (same server and key as [model]). */
    val fallbackModel: String? = null,
    val apiKey: String? = null,
    val structuredOutput: Boolean = true,
    val timeout: Duration = Duration.ofSeconds(90),
    /** One deadline for all model calls of a chat turn (ADR 0021 R29.5), below the clients' 120 s. */
    val turnDeadline: Duration = Duration.ofSeconds(110),
    /** USER messages per user per local day (a runaway guard). */
    val dailyChatLimit: Int = 40,
    /** ADR 0029: hosts of an OpenAI-compatible base URL whose models all read photos (`image_url` parts). Besides these only Gemini models behind Perplexity do (P4); the rest gets 422 PHOTO_UNSUPPORTED. */
    val imageHosts: List<String> = listOf("generativelanguage.googleapis.com"),
    /** ADR 0021 R43 (backlog B12): count the days on which an open card disagrees with Vandaag's call (`OPENCOACH_ONE_VOICE_CHECK`). Off by default; temporary. */
    val oneVoiceCheck: Boolean = false,
    /** ADR 0043 C5: the owner's price of [model] in USD per million tokens (`OPENCOACH_COACH_INPUTUSDPERMILLION` / `OUTPUTUSDPERMILLION`); both or neither, else none. */
    val inputUsdPerMillion: BigDecimal? = null,
    val outputUsdPerMillion: BigDecimal? = null,
) {
    /** True when the environment configures the owner's model (ADR 0021 R16.2): `managedBy: ENV`, read-only in the UI. */
    val configured: Boolean get() = provider.isNotBlank() && provider != "none"

    override fun toString() = "CoachProperties(provider=$provider)"
}
