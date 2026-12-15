package dev.garmincoach.mobile

import java.io.File
import java.net.URI
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * ADR 0021 R49.3: the iOS shell opens a "safari" route only for `ExternalPages.hosts` (ShellModel.swift) and drops any other link
 * without a word (R48's Perplexity link did nothing until the first tester found it). Kotlin and Swift share no compiler here, so
 * this reads both sources.
 */
class SafariLinksLintTest {
    private val root = File("..").canonicalFile

    private fun text(extension: String, vararg dirs: String): String = dirs.flatMap { dir ->
        File(root, dir).walkTopDown().onEnter { it.name != "build" }.filter { it.isFile && it.extension == extension }.toList()
    }.joinToString("\n") { it.readText() }

    private val kotlin = text("kt", "ui/src/commonMain", "ui/src/iosMain", "shared/src/commonMain", "shared/src/iosMain")
    private val swift = text("swift", "iosApp")

    @Test
    fun `every link a page sends to the safari route has a host the iOS shell opens`() {
        val sent = Regex("""[nN]avigate\("safari", (\w+)\)""").findAll(kotlin).map { it.groupValues[1] }.toList()
        assertTrue(sent.isNotEmpty(), "the scan finds the safari links under $root")
        assertEquals(Regex("\"safari\"").findAll(kotlin).count(), sent.size, "send a safari link as navigate(\"safari\", A_CONST), so this test can read it")
        val urls = Regex("const val (\\w+) = \"(https://[^\"]+)\"").findAll(kotlin).associate { it.groupValues[1] to it.groupValues[2] }
        val list = Regex("""static let hosts: Set<String> = \[([^\]]*)\]""").find(swift)?.groupValues?.get(1).orEmpty()
        val hosts = Regex("\"([^\"]+)\"").findAll(list).map { it.groupValues[1] }.toSet()
        val dropped = sent.toSet().filter { name -> urls[name]?.let { URI(it).host } !in hosts }
        assertTrue(dropped.isEmpty(), "the iOS shell drops these links silently; add the host to ExternalPages.hosts (ShellModel.swift): $dropped, hosts $hosts")
    }

    @Test
    fun `every safari case in the shell asks ExternalPages and keeps no list of its own`() {
        val cases = Regex("""case "safari":""").findAll(swift).count()
        val asked = Regex("""case "safari":\s*(?://[^\n]*\n\s*)*if let url = ExternalPages\.url\(next\.arg\)""").findAll(swift).count()
        assertTrue(cases > 0, "the scan finds the shell's safari cases")
        assertEquals(cases, asked, "a safari case decides by itself which page opens")
    }
}
