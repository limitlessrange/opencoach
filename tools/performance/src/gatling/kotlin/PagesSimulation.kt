import io.gatling.javaapi.core.ChainBuilder
import io.gatling.javaapi.core.CoreDsl.atOnceUsers
import io.gatling.javaapi.core.CoreDsl.exec
import io.gatling.javaapi.core.CoreDsl.global
import io.gatling.javaapi.core.CoreDsl.responseTimeInMillis
import io.gatling.javaapi.core.CoreDsl.scenario
import io.gatling.javaapi.core.Simulation
import io.gatling.javaapi.http.HttpDsl.http
import io.gatling.javaapi.http.HttpDsl.status
import java.io.File
import java.util.concurrent.ConcurrentLinkedQueue

/**
 * One person opens every page of two servers, the old release and the new version, in turns: so what else the machine does
 * weighs on both. One request at a time: a server has a handful of users, and the question is how long one page takes.
 * tools/performance-check.sh starts it, gives the environment below and compares the two from the file [TIMES]: Gatling's own
 * report is for people, its files change with a version.
 */
class PagesSimulation : Simulation() {
    private val servers = listOf("old" to env("OLD_URL"), "new" to env("NEW_URL"))
    private val pages = env("PAGES").split(' ')
    private val warmUp = env("WARM_UP").toInt()
    private val rounds = env("ROUNDS").toInt()
    private val file = File(env("TIMES"))

    /** `old <tab> /api/home <tab> 12` per measured request. */
    private val times = ConcurrentLinkedQueue<String>()

    private fun env(name: String): String = System.getenv(name) ?: error("$name is not set: run tools/performance-check.sh")

    private fun open(server: Pair<String, String>, page: String, counts: Boolean): ChainBuilder {
        val (name, url) = server
        val request = http("$name $page").get(url + page).check(status().`is`(200), responseTimeInMillis().saveAs("ms"))
        if (!counts) return exec(request.silent())
        return exec(request).exec { session -> session.also { times += "$name\t$page\t${it.getInt("ms")}" } }
    }

    /** Every page once on both servers; which one goes first changes per round. */
    private fun round(number: Int, counts: Boolean): List<ChainBuilder> {
        val order = if (number % 2 == 0) servers else servers.reversed()
        return pages.flatMap { page -> order.map { open(it, page, counts) } }
    }

    init {
        val steps = (0 until warmUp).flatMap { round(it, counts = false) } + (0 until rounds).flatMap { round(it, counts = true) }
        setUp(scenario("pages").exec(steps).injectOpen(atOnceUsers(1)))
            .assertions(global().failedRequests().count().shouldBe(0L))
    }

    override fun after() = file.writeText(times.joinToString("\n", postfix = "\n"))
}
