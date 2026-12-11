import com.fasterxml.jackson.databind.ObjectMapper
import dev.garmincoach.garmin.buildtools.JsonCodec
import dev.garmincoach.garmin.buildtools.SpecExtractor
import dev.garmincoach.garmin.buildtools.SpecFlattener
import dev.garmincoach.garmin.buildtools.SpecPinMismatchException
import dev.garmincoach.garmin.buildtools.ensureSpecMatchesPin
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration

private const val SPEC_TITLE = "Garmin Connect Personal API"
private val mapper = ObjectMapper()

/** The shared build tools (garmin-client/src/buildTools, JDK only) over Jackson 2. */
private val jackson2 = object : JsonCodec {
    override fun parse(text: String): Any? = mapper.readValue(text, Any::class.java)
    override fun write(tree: Any?): String = mapper.writeValueAsString(tree)
}

/**
 * Fetches Garmin's Personal API spec from the PUBLIC developer docs site (never from the API host, never with a key),
 * and checks it against the committed pin (ADR 0039 phase 3 P1, ADR 0003 "trust upstream", made deliberate).
 * An existing output that matches the pin is kept without touching the network, so offline builds work after one fetch.
 */
abstract class FetchGarminSpec : DefaultTask() {
    @get:Input
    abstract val pageUrl: Property<String>

    /** The committed SHA-256 of the canonical form (one hex line). */
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val pin: RegularFileProperty

    @get:OutputFile
    abstract val output: RegularFileProperty

    @TaskAction
    fun fetch() {
        val out = output.get().asFile
        val rejected = out.resolveSibling(out.nameWithoutExtension + ".rejected.json")
        val fetched = try {
            ensureSpecMatchesPin(pin.get().asFile.readText().trim(), out, rejected, jackson2, ::download)
        } catch (e: SpecPinMismatchException) {
            throw GradleException(e.message ?: "Garmin published a new spec", e)
        }
        if (!fetched) logger.lifecycle("Garmin spec already present and matches the pin: no download.")
    }

    private fun download(): String {
        val client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL).connectTimeout(Duration.ofSeconds(20)).build()
        val page = URI.create(pageUrl.get())
        val script = get(client, SpecExtractor.scriptUrl(get(client, page), page))
        return SpecExtractor.extractSpec(script) { literal ->
            runCatching { mapper.readTree(literal).path("info").path("title").asText() == SPEC_TITLE }.getOrDefault(false)
        }
    }

    private fun get(client: HttpClient, uri: URI): String {
        val request = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(60)).header("User-Agent", "opencoach-build").GET().build()
        val response = client.send(request, HttpResponse.BodyHandlers.ofString())
        if (response.statusCode() != 200) throw GradleException("GET $uri answered HTTP ${response.statusCode()}")
        return response.body()
    }
}

/** Writes the flattened, names-only view of a spec (`build/garmin/personal-api-schemas.txt`), for people and agents. */
abstract class FlattenGarminSpec : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val spec: RegularFileProperty

    /** What the header says the text was generated from. */
    @get:Input
    abstract val sourceLabel: Property<String>

    @get:OutputFile
    abstract val output: RegularFileProperty

    @TaskAction
    fun flatten() {
        val out = output.get().asFile
        out.parentFile.mkdirs()
        out.writeText(SpecFlattener.flatten(jackson2.parse(spec.get().asFile.readText()), sourceLabel.get()))
    }
}
