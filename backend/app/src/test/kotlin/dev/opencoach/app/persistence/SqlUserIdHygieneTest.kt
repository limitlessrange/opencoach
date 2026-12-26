package dev.opencoach.app.persistence

import dev.opencoach.app.scope.UserScope
import dev.opencoach.app.support.ALL_DATA_TABLES
import dev.opencoach.app.support.TestPostgres
import org.assertj.core.api.Assertions.assertThat
import org.flywaydb.core.Flyway
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.datasource.DriverManagerDataSource
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.extension
import kotlin.io.path.isRegularFile
import kotlin.io.path.name
import kotlin.io.path.readText
import kotlin.io.path.relativeTo

/**
 * ADR 0019 U14/U15 source hygiene. Row-level security is the safety net; the rule is that every statement names its
 * user explicitly, so:
 *
 * - every SQL string literal in main Kotlin that references one of the 28 data tables names `user_id`: each aliased
 *   data table its own `alias.user_id`, each INSERT its column list, and every other reference (subselects, unaliased
 *   joins) one more bare `user_id`. Pieces joined with `+`, raw strings and string constants used as templates are
 *   joined and resolved first. A SQL string the scanner cannot classify (a table name from a template, a data table
 *   in a place it does not understand) fails too, unless allow-listed with a reason;
 * - only `UserScope.kt` (UserScope + ScopedDataSource) and the migrations may switch roles or touch the
 *   `garmincoach.user_id` setting;
 * - no `user_id` column has a default any more (U19.2 dropped the U15 staging default), so a statement that forgets
 *   its user fails on NOT NULL.
 *
 * The scanners are proved on fixtures first (a deliberately bad literal must fire), so a scanner that silently
 * matches nothing cannot pass.
 */
@Tag("guard")
class SqlUserIdHygieneTest {

    // ------------------------------------------------------------------------------------------- the main sources

    @Test
    fun `every SQL string in main code that touches a data table names user_id for each table it reads or writes`() {
        val files = kotlinMainFiles()
        val findings = SqlScanner.scan(files.associate { it.relativeTo(backendRoot).toString() to it.readText() })

        // The scanner really saw the persistence SQL (not zero statements because of a path or parsing slip).
        val checked = findings.filter { it.kind == SqlScanner.Kind.OK }
        assertThat(checked.map { it.file.substringAfterLast('/') }.toSet())
            .describedAs("files whose data-table SQL was checked")
            .contains("JdbcWellnessRepository.kt", "JdbcActivityRepository.kt", "JdbcWorkoutQueries.kt", "JdbcGarminConnectionRepository.kt")
        assertThat(checked.size).describedAs("data-table statements checked").isGreaterThan(MIN_STATEMENTS)

        val problems = findings.filter { it.kind != SqlScanner.Kind.OK && SQL_ALLOW_LIST.none { allowed -> allowed.covers(it) } }
        assertThat(problems)
            .describedAs(
                "SQL on a data table without user_id (or not classifiable): name user_id for every table, or allow-list with a reason\n" +
                    problems.joinToString("\n") { "${it.kind} ${it.file}:${it.line}: ${it.detail}\n    ${it.sql.take(400)}" },
            )
            .isEmpty()
        val unusedAllowList = SQL_ALLOW_LIST.filter { allowed -> findings.none { it.kind != SqlScanner.Kind.OK && allowed.covers(it) } }
        assertThat(unusedAllowList.map { it.piece }).describedAs("allow-list entries that match nothing any more").isEmpty()
        assertThat(allowListProblems(findings)).describedAs("allow-listed statements without user_id").isEmpty()
    }

    @Test
    fun `an allow-listed statement that lost its user_id is still reported`() {
        val file = SQL_ALLOW_LIST.first { it.piece.contains("⟨date.column⟩ < :keepFrom") && it.piece.startsWith("DELETE") }.file
        val without = SqlScanner.Finding(
            SqlScanner.Kind.UNCLASSIFIABLE, file, 1, "DELETE FROM ⟨table.name⟩ WHERE 1 = 1 AND ⟨date.column⟩ < :keepFrom", "a table name from a template",
        )
        val with = without.copy(sql = "DELETE FROM ⟨table.name⟩ WHERE user_id = :userId AND ⟨date.column⟩ < :keepFrom")
        assertThat(SQL_ALLOW_LIST.any { it.covers(with) }).isTrue()
        assertThat(allowListProblems(listOf(with))).isEmpty()
        // Without user_id the real entries (whose pieces name it) no longer cover the statement, so the main test lists it as a problem ...
        assertThat(SQL_ALLOW_LIST.none { it.covers(without) }).isTrue()
        // ... and an entry that did cover it would still be reported, because the statement names no user_id.
        val lax = AllowedSql(file, "⟨date.column⟩ < :keepFrom", "a piece that does not name user_id")
        assertThat(allowListProblems(listOf(without), listOf(lax))).hasSize(1)
    }

    @Test
    fun `only UserScope and the migrations switch roles or set the garmincoach user_id setting`() {
        val files = Files.walk(backendRoot).use { paths ->
            paths.filter { it.isRegularFile() && MAIN_DIRS.any { dir -> it.relativeTo(backendRoot).toString().startsWith(dir) } }.toList()
        }
        assertThat(files.map { it.name }).contains("UserScope.kt", "V13__multi_user.sql", "afterMigrate.sql", "JdbcActivityRepository.kt")

        val outside = files.filter { file -> ROLE_ALLOWED.keys.none { file.relativeTo(backendRoot).toString().startsWith(it) } }
        val hits = outside.flatMap { file -> RoleScanner.hits(file.readText()).map { "${file.relativeTo(backendRoot)}: $it" } }
        assertThat(hits).describedAs("role or user-setting statements outside UserScope.kt and the migrations").isEmpty()

        // The allowed places really are where the switch lives (otherwise the exemption is stale).
        val userScope = files.single { it.name == "UserScope.kt" }.readText()
        assertThat(RoleScanner.hits(userScope)).contains("SET ROLE", "garmincoach.user_id")
    }

    // ------------------------------------------------------------------------------------------- the schema (U19.2)

    @Test
    fun `no user_id column has a default, on every data table and the login tables`() {
        val postgres = TestPostgres.newDatabase()
        val source = DriverManagerDataSource(postgres.url, postgres.user, postgres.secret)
        Flyway.configure().dataSource(source).load().migrate()
        val defaults = JdbcTemplate(source).query(
            "SELECT table_name, column_default FROM information_schema.columns WHERE table_schema = 'public' AND column_name = 'user_id'",
        ) { rs, _ -> rs.getString("table_name") to rs.getString("column_default") }.toMap()

        assertThat(defaults.keys).containsExactlyInAnyOrderElementsOf(ALL_DATA_TABLES + "auth_session" + "second_factor" + "recovery_code")
        assertThat(defaults.filterValues { it != null }).describedAs("user_id columns with a default").isEmpty()
    }

    // ------------------------------------------------------------------------------------------- the scanners fire

    @Test
    fun `the SQL scanner fires on known bad SQL and passes the same SQL with user_id`() {
        val bad = SqlScanner.scan(mapOf("Fixture.kt" to BAD_FIXTURE)).filter { it.kind != SqlScanner.Kind.OK }
        assertThat(bad.map { it.line to it.kind }).containsExactly(
            4 to SqlScanner.Kind.MISSING_USER_ID, // plain WHERE without user_id
            6 to SqlScanner.Kind.MISSING_USER_ID, // " + joined pieces, user_id nowhere
            9 to SqlScanner.Kind.MISSING_USER_ID, // INSERT column list without user_id (the DEFAULT would fill it)
            14 to SqlScanner.Kind.MISSING_USER_ID, // join: the second alias has no user_id
            18 to SqlScanner.Kind.MISSING_USER_ID, // subselect without its own user_id
            24 to SqlScanner.Kind.MISSING_USER_ID, // a constant used as a template, user_id nowhere
            24 to SqlScanner.Kind.UNCLASSIFIABLE, // table name from a template
            25 to SqlScanner.Kind.UNCLASSIFIABLE, // comma join: a data table where the scanner does not look
            26 to SqlScanner.Kind.MISSING_USER_ID, // INSERT without a column list
        )
        assertThat(bad.first { it.line == 6 }.sql).contains("FROM sleep WHERE calendar_date = :d ORDER BY 1")

        val good = SqlScanner.scan(mapOf("Fixture.kt" to GOOD_FIXTURE))
        assertThat(good.filter { it.kind != SqlScanner.Kind.OK }).describedAs("the same statements with user_id").isEmpty()
        assertThat(good.filter { it.kind == SqlScanner.Kind.OK }).hasSize(GOOD_STATEMENTS)
    }

    @Test
    fun `the role scanner fires on every forbidden statement`() {
        val text = """
            x.execute("RESET ROLE")
            x.execute("set role postgres")
            x.execute("SET SESSION AUTHORIZATION DEFAULT")
            x.execute("SELECT set_config('role', 'postgres', false)")
            x.execute("SET garmincoach.user_id = 2")
        """.trimIndent()
        assertThat(RoleScanner.hits(text)).containsExactlyInAnyOrder(
            "RESET ROLE", "SET ROLE", "SET SESSION AUTHORIZATION", "set_config('role'", "garmincoach.user_id",
        )
        assertThat(RoleScanner.hits("""val sql = "SELECT role FROM app_user" // the user's role""")).isEmpty()
    }

    private companion object {
        val backendRoot: Path = generateSequence(Path.of("").toAbsolutePath()) { it.parent }
            .first { Files.exists(it.resolve("settings.gradle.kts")) && Files.isDirectory(it.resolve("app")) }

        val MAIN_DIRS = listOf("app/src/main/", "core/src/main/", "garmin-client/src/main/", "garmin-stub/src/main/", "push-relay/src/main/")

        /** Where switching roles or setting `garmincoach.user_id` belongs (ADR 0019 U2, U3, U16). */
        val ROLE_ALLOWED: Map<String, String> = mapOf(
            "app/src/main/kotlin/dev/opencoach/app/scope/UserScope.kt" to
                "UserScope sets garmincoach.user_id per scope; ScopedDataSource runs SET ROLE garmincoach_app at checkout (U2, U3)",
            "app/src/main/resources/db/migration/" to "V13 and afterMigrate.sql create the role and the policies as the owner (U3, U16); V13 set and V38 dropped the staging default (U15, U19.2)",
        )

        /**
         * SQL that may reference a data table without naming `user_id`, by file and a piece of the statement as the scanner renders it (see [AllowedSql]), with the reason; a line number is no key.
         * Only the statements whose table name comes from `OwnTables` (a template the scanner cannot classify); every other data-table statement names its user.
         */
        val SQL_ALLOW_LIST: List<AllowedSql> = listOf(
            AllowedSql(
                "app/src/main/kotlin/dev/opencoach/app/persistence/JdbcOwnData.kt", "FROM ⟨quote(table.name)⟩ WHERE user_id = ?",
                "ADR 0049 1.1: the table comes from the one list OwnTables.EXPORTED, never from a request (AccountExporterTest: a ZIP holds nothing of a second user)",
            ),
            AllowedSql(
                "app/src/main/kotlin/dev/opencoach/app/persistence/JdbcOwnRetention.kt", "DELETE FROM ⟨table.name⟩ WHERE user_id = :userId AND ⟨retention.column⟩ < :cutoff",
                "ADR 0049 2.2: the table is a Chats table of OwnTables.EXPORTED (JdbcOwnRetentionTest: the second user's rows stay, in every table)",
            ),
            AllowedSql(
                "app/src/main/kotlin/dev/opencoach/app/persistence/JdbcOwnRetention.kt", "DELETE FROM ⟨table.name⟩ WHERE user_id = :userId AND ⟨date.column⟩ < :keepFrom",
                "ADR 0049 2.2: the table is a History table of OwnTables.EXPORTED (JdbcOwnRetentionTest: the second user's rows stay, in every table)",
            ),
            AllowedSql(
                "app/src/main/kotlin/dev/opencoach/app/persistence/JdbcOwnRetention.kt", "DELETE FROM ⟨table.name⟩ WHERE user_id = :userId AND ⟨date.column⟩ < :cutoff",
                "ADR 0049 2.2: the table is a History table of OwnTables.EXPORTED (JdbcOwnRetentionTest: the second user's rows stay, in every table)",
            ),
            AllowedSql(
                "app/src/main/kotlin/dev/opencoach/app/persistence/JdbcOwnRetention.kt", "::date AS d FROM ⟨table.name⟩ WHERE user_id = :userId AND ⟨date.column⟩ < :keepFrom",
                "ADR 0049 2.5: the preview's day count, a History table of OwnTables.EXPORTED (JdbcOwnRetentionTest: one old row alone gives one day, a second user's rows are not counted)",
            ),
            AllowedSql(
                "app/src/main/kotlin/dev/opencoach/app/persistence/JdbcOwnRetention.kt", "AT TIME ZONE :zone)::date AS d FROM ⟨table.name⟩ WHERE user_id = :userId",
                "ADR 0049 2.5: the preview's day count of a Moment table of OwnTables.EXPORTED (same test)",
            ),
            AllowedSql(
                "app/src/main/kotlin/dev/opencoach/app/persistence/JdbcGarminRetention.kt",
                "UPDATE ⟨table⟩ SET raw = NULL WHERE user_id = :userId AND ctid IN (SELECT ctid FROM ⟨table⟩ WHERE user_id = :userId AND raw IS NOT NULL AND calendar_date < :before",
                "ADR 0046 2.2: the table is one of the private list BY_CALENDAR_DATE, never from a request (GarminDataRetentionEndToEndTest: the other person's raw stays, in every table)",
            ),
            AllowedSql(
                "app/src/main/kotlin/dev/opencoach/app/persistence/JdbcGarminRetention.kt",
                "UPDATE ⟨table⟩ SET raw = NULL WHERE user_id = :userId AND ctid IN (SELECT ctid FROM ⟨table⟩ WHERE user_id = :userId AND raw IS NOT NULL AND synced_at < :before",
                "ADR 0046 2.2: the table is one of the private list BY_SYNCED_AT, never from a request (same test)",
            ),
        )

        /** An entry of [SQL_ALLOW_LIST]: the statement of [file] that contains [piece] (as the scanner renders it) may name its table from a template. */
        data class AllowedSql(val file: String, val piece: String, val reason: String) {
            fun covers(finding: SqlScanner.Finding) = finding.file == file && finding.sql.contains(piece)
        }

        /** An allow-listed statement still has to name its user: the list only excuses the table name that comes from a template. */
        fun allowListProblems(findings: List<SqlScanner.Finding>, allowList: List<AllowedSql> = SQL_ALLOW_LIST): List<String> = findings
            .filter { it.kind != SqlScanner.Kind.OK && allowList.any { allowed -> allowed.covers(it) } }
            .filter { !Regex("""(?<![\w.])user_id\b""").containsMatchIn(it.sql) }
            .map { "${it.file}:${it.line} is allow-listed but names no user_id: ${it.sql.take(200)}" }

        /** A floor, not the exact count (109 data-table statements when this test was written). */
        const val MIN_STATEMENTS = 100

        fun kotlinMainFiles(): List<Path> = Files.walk(backendRoot).use { paths ->
            paths.filter {
                it.isRegularFile() && it.extension == "kt" && MAIN_DIRS.any { dir -> it.relativeTo(backendRoot).toString().startsWith("${dir}kotlin/") }
            }.toList()
        }

        // Line numbers are asserted above: keep the statements on these lines.
        val BAD_FIXTURE = """
            package fixture
            class Bad(private val jdbc: Any) {
                private val columns = "steps, resting_heart_rate"
                fun a() = q("SELECT ${'$'}columns FROM daily_summary WHERE calendar_date = :d")
                fun b() = q(
                    "SELECT score_overall " +
                        "FROM sleep WHERE calendar_date = :d ORDER BY 1",
                )
                fun c() = q(${"\"\"\""}
                    INSERT INTO morning_checkin (calendar_date, energy, created_at, updated_at)
                    VALUES (:d, :e, now(), now())
                    ${"\"\"\""}.trimIndent())
                fun d() = q(
                    ${"\"\"\""}SELECT a.name, s.reps FROM activity a JOIN strength_set s ON s.activity_id = a.activity_id
                       WHERE a.user_id = :userId${"\"\"\""},
                )
                fun e() = q(
                    ""${'"'}
                    SELECT name FROM activity WHERE user_id = :userId
                      AND activity_id IN (SELECT activity_id FROM activity_route_point)
                    ""${'"'}.trimIndent(),
                )
                // a constant used in a template
                fun f() = q("${'$'}SELECT_ALL WHERE id = 1"); fun g(t: String) = q("DELETE FROM ${'$'}t WHERE user_id = :u")
                fun h() = q("SELECT 1 FROM app_user u, journal_entry j WHERE u.id = 1")
                fun i() = q("INSERT INTO garmin_connection DEFAULT VALUES")
                private companion object { const val SELECT_ALL = "SELECT * FROM hrv" }
            }
        """.trimIndent()

        const val GOOD_STATEMENTS = 7

        val GOOD_FIXTURE = """
            package fixture
            class Good(private val jdbc: Any) {
                private val columns = "steps, resting_heart_rate"
                fun a() = q("SELECT ${'$'}columns FROM daily_summary WHERE user_id = :userId AND calendar_date = :d")
                fun b() = q(
                    "SELECT score_overall " +
                        "FROM sleep WHERE user_id = :userId AND calendar_date = :d ORDER BY 1",
                )
                fun c() = q(${"\"\"\""}
                    INSERT INTO morning_checkin (user_id, calendar_date, energy, created_at, updated_at)
                    VALUES (:userId, :d, :e, now(), now())
                    ON CONFLICT (user_id, calendar_date) DO UPDATE SET energy = EXCLUDED.energy
                    ${"\"\"\""}.trimIndent())
                fun d() = q(
                    ${"\"\"\""}SELECT a.name, s.reps FROM activity a JOIN strength_set s ON s.user_id = a.user_id AND s.activity_id = a.activity_id
                       WHERE a.user_id = :userId${"\"\"\""},
                )
                fun e() = q(
                    ""${'"'}
                    SELECT name FROM activity WHERE user_id = :userId
                      AND activity_id IN (SELECT activity_id FROM activity_route_point WHERE user_id = :userId)
                    ""${'"'}.trimIndent(),
                )
                fun f() = q("${'$'}SELECT_ALL WHERE user_id = :userId")
                fun g() = q("SELECT username, role FROM app_user WHERE id = :id") // not a data table
                fun h() = q("UPDATE garmin_connection SET rejected_at = NULL WHERE user_id = :userId")
                fun i() = log.info("Synced {} activity days for user {}", n, u) // no SQL
                private companion object { const val SELECT_ALL = "SELECT * FROM hrv" }
            }
        """.trimIndent()
    }
}

/** Forbidden role and user-setting statements (ADR 0019 U3, U15), case-insensitive. */
internal object RoleScanner {
    private val PATTERNS = listOf(
        "RESET ROLE" to Regex("""\bRESET\s+ROLE\b""", RegexOption.IGNORE_CASE),
        "SET ROLE" to Regex("""\bSET\s+ROLE\b""", RegexOption.IGNORE_CASE),
        "SET SESSION AUTHORIZATION" to Regex("""\bSET\s+SESSION\s+AUTHORIZATION\b""", RegexOption.IGNORE_CASE),
        "set_config('role'" to Regex("""set_config\s*\(\s*'role'""", RegexOption.IGNORE_CASE),
        "garmincoach.user_id" to Regex("""garmincoach\.user_id""", RegexOption.IGNORE_CASE),
    )

    fun hits(text: String): List<String> = PATTERNS.filter { (_, regex) -> regex.containsMatchIn(text) }.map { it.first }
}

/**
 * Finds the string literals of Kotlin sources (regular and raw, with `$name`/`${expr}` templates), joins pieces that
 * are concatenated with `+`, resolves templates that name a string constant of the scanned sources, and checks every
 * SQL statement that references a data table for `user_id`.
 */
internal object SqlScanner {
    enum class Kind { OK, MISSING_USER_ID, UNCLASSIFIABLE }

    data class Finding(val kind: Kind, val file: String, val line: Int, val sql: String, val detail: String) {
        val key: String get() = "$file:$line"
    }

    private sealed interface Part
    private data class Text(val text: String) : Part
    private data class Template(val expr: String) : Part

    private data class Literal(val start: Int, val end: Int, val parts: List<Part>)

    /**
     * Literals joined with `+`. [dynamicBefore]/[dynamicAfter]: a non-literal is concatenated there. [constant]: the
     * name of the `val` this group initialises, if any.
     */
    private class Group(val literals: List<Literal>, val dynamicBefore: Boolean, val dynamicAfter: Boolean, val constant: String?) {
        val start get() = literals.first().start
        val parts get() = literals.flatMap { it.parts }
    }

    private val DATA = ALL_DATA_TABLES.toSet()
    private val REF = Regex("""\b(FROM|JOIN|INTO|UPDATE)\s+(?:ONLY\s+)?([A-Za-z_][A-Za-z0-9_]*|⟨[^⟩]*⟩)""", RegexOption.IGNORE_CASE)
    private val SQL_START = Regex("""^\s*(SELECT|INSERT|UPDATE|DELETE|WITH)\b""", RegexOption.IGNORE_CASE)
    private val SQL_WORDS = Regex("""\b(SELECT|INSERT|UPDATE|DELETE|FROM|WHERE|JOIN|VALUES)\b""")
    private val CONSTANT = Regex("""\bval\s+([A-Za-z_][A-Za-z0-9_]*)\s*(?::\s*String\s*)?=\s*$""")
    private val IDENTIFIER = Regex("""[A-Za-z_][A-Za-z0-9_.]*""")

    /**
     * Data tables that are also a column name, so a bare mention is not a stray table reference (their references
     * after FROM/JOIN/INTO/UPDATE are still checked).
     */
    private val COLUMNS_NAMED_LIKE_A_TABLE = mapOf(
        "fitness_age" to "fitness_age.fitness_age is a column (V1)",
        "activity" to "body_profile.activity is a column (V47, ADR 0033 section 5.4)",
    )
    private val NOT_ALIAS = setOf(
        "WHERE", "JOIN", "LEFT", "RIGHT", "INNER", "OUTER", "FULL", "CROSS", "NATURAL", "LATERAL", "ON", "USING", "SET", "ORDER",
        "GROUP", "LIMIT", "OFFSET", "UNION", "EXCEPT", "INTERSECT", "FOR", "RETURNING", "VALUES", "DEFAULT", "HAVING", "WINDOW",
        "AND", "OR", "SELECT", "WITH", "AS",
    )

    fun scan(files: Map<String, String>): List<Finding> {
        val groupsByFile = files.mapValues { (_, source) -> groups(source) }
        val constants = groupsByFile.mapValues { (_, groups) -> groups.filter { it.constant != null }.associateBy { checkNotNull(it.constant) } }
        val global = constants.values.flatMap { it.entries }.associate { it.key to it.value }
        // A constant used as a template is a fragment: it is checked where it is used, joined with the rest.
        val used = groupsByFile.values.flatten().flatMap { g -> g.parts.filterIsInstance<Template>().map { it.expr.trim().substringAfterLast('.') } }.toSet()
        return groupsByFile.flatMap { (file, groups) ->
            val source = checkNotNull(files[file])
            groups.filter { it.constant == null || it.constant !in used }.mapNotNull { g ->
                val sql = render(g, constants.getValue(file), global, depth = 0)
                classify(sql)?.let { (kind, detail) -> Finding(kind, file, lineOf(source, g.start), sql, detail) }
            }
        }
    }

    private fun lineOf(source: String, offset: Int) = source.substring(0, offset).count { it == '\n' } + 1

    /** The SQL text: constants resolved, any other template as `⟨expr⟩`, a concatenated non-literal as `⟨+⟩`. */
    private fun render(g: Group, local: Map<String, Group>, global: Map<String, Group>, depth: Int): String {
        val text = g.parts.joinToString("") { part ->
            when (part) {
                is Text -> part.text
                is Template -> {
                    val expr = part.expr.trim()
                    val constant = if (IDENTIFIER.matches(expr)) expr.substringAfterLast('.').let { local[it] ?: global[it] } else null
                    if (constant != null && depth < MAX_DEPTH) render(constant, local, global, depth + 1) else "⟨$expr⟩"
                }
            }
        }
        return (if (g.dynamicBefore) "⟨+⟩" else "") + text + (if (g.dynamicAfter) "⟨+⟩" else "")
    }

    /** Null when the text is not SQL on a data table (nothing to check). */
    private fun classify(sql: String): Pair<Kind, String>? {
        val isSql = SQL_START.containsMatchIn(sql) || SQL_WORDS.findAll(sql).count() >= 2
        if (!isSql) return null
        val refs = REF.findAll(sql).toList()
        val dynamicTable = refs.firstOrNull { it.groupValues[2].startsWith("⟨") }
        val dataRefs = refs.filter { it.groupValues[2].lowercase() in DATA }
        // A data table named where the scanner does not look: not after FROM/JOIN/INTO/UPDATE, not as `table.column`.
        val known = dataRefs.map { checkNotNull(it.groups[2]).range.first }.toSet()
        val stray = (DATA - COLUMNS_NAMED_LIKE_A_TABLE.keys)
            .flatMap { table -> Regex("""(?<![\w.])$table\b(?!\s*\.)""").findAll(sql).map { it.range.first to table } }
            .filter { (at, _) -> at !in known }
        return when {
            dynamicTable != null -> Kind.UNCLASSIFIABLE to "a table name from a template: ${dynamicTable.value}"
            stray.isNotEmpty() -> Kind.UNCLASSIFIABLE to "a data table outside FROM/JOIN/INTO/UPDATE: ${stray.map { it.second }.distinct()}"
            dataRefs.isEmpty() -> null
            else -> missingUserId(sql, dataRefs)?.let { Kind.MISSING_USER_ID to it } ?: (Kind.OK to "${dataRefs.size} data-table reference(s)")
        }
    }

    /** Null when every data-table reference has its `user_id`, else what is missing. */
    private fun missingUserId(sql: String, refs: List<MatchResult>): String? {
        val missing = mutableListOf<String>()
        var bareNeeded = 0
        for (ref in refs) {
            val keyword = ref.groupValues[1].uppercase()
            val table = ref.groupValues[2].lowercase()
            val after = sql.substring(ref.range.last + 1)
            if (keyword == "INTO") {
                val columns = Regex("""^\s*\(([^)]*)\)""").find(after)?.groupValues?.get(1)
                if (columns == null || !Regex("""\buser_id\b""").containsMatchIn(columns)) missing += "INSERT INTO $table names no user_id column"
                continue
            }
            val alias = Regex("""^\s+(?:AS\s+)?([A-Za-z_][A-Za-z0-9_]*)""", RegexOption.IGNORE_CASE).find(after)?.groupValues?.get(1)
                ?.takeIf { it.uppercase() !in NOT_ALIAS }
            if (alias != null) {
                if (!Regex("""\b$alias\.user_id\b""").containsMatchIn(sql)) missing += "$keyword $table $alias: no $alias.user_id"
            } else {
                bareNeeded++
            }
        }
        val bare = Regex("""(?<![\w.])user_id\b""").findAll(sql).count() +
            refs.map { it.groupValues[2] }.distinct().sumOf { table -> Regex("""\b$table\.user_id\b""").findAll(sql).count() }
        if (bare < bareNeeded) missing += "$bareNeeded unaliased data-table reference(s) but $bare user_id"
        return missing.takeIf { it.isNotEmpty() }?.joinToString("; ")
    }

    // ------------------------------------------------------------------------------------------- the lexer

    private fun groups(source: String): List<Group> {
        val literals = literals(source)
        val groups = mutableListOf<Group>()
        var i = 0
        while (i < literals.size) {
            val before = stripComments(source.substring(if (i == 0) 0 else literals[i - 1].end, literals[i].start))
            var j = i
            while (j + 1 < literals.size && between(source, literals[j].end, literals[j + 1].start) == "+") j++
            val tail = between(source, literals[j].end, if (j + 1 < literals.size) literals[j + 1].start else source.length)
            groups += Group(
                literals.subList(i, j + 1).toList(),
                dynamicBefore = before.trimEnd().endsWith("+"),
                dynamicAfter = tail.startsWith("+"),
                constant = CONSTANT.find(before)?.groupValues?.get(1),
            )
            i = j + 1
        }
        return groups
    }

    /** The code between two literals without whitespace, comments and `.trimIndent()`/`.trimMargin()` calls. */
    private fun between(source: String, from: Int, to: Int): String = stripComments(source.substring(from, to))
        .replace(Regex("""\.trim(Indent|Margin)\(\)"""), "")
        .replace(Regex("""\s+"""), "")

    private fun stripComments(code: String): String = code.replace(Regex("""//[^\n]*"""), "").replace(Regex("""/\*.*?\*/""", RegexOption.DOT_MATCHES_ALL), "")

    private fun literals(source: String): List<Literal> {
        val out = mutableListOf<Literal>()
        var i = 0
        while (i < source.length) {
            when {
                source.startsWith("//", i) -> i = source.indexOf('\n', i).let { if (it < 0) source.length else it }
                source.startsWith("/*", i) -> i = skipBlockComment(source, i)
                source[i] == '\'' -> i = skipChar(source, i)
                source[i] == '"' -> {
                    val literal = string(source, i)
                    out += literal
                    i = literal.end
                }
                else -> i++
            }
        }
        return out
    }

    private fun skipBlockComment(source: String, start: Int): Int {
        var depth = 0
        var i = start
        while (i < source.length) {
            if (source.startsWith("/*", i)) {
                depth++
                i += 2
            } else if (source.startsWith("*/", i)) {
                depth--
                i += 2
                if (depth == 0) return i
            } else {
                i++
            }
        }
        error("Unterminated block comment")
    }

    private fun skipChar(source: String, start: Int): Int {
        var i = start + 1
        if (source[i] == '\\') i++
        i++
        while (i < source.length && source[i] != '\'') i++
        return i + 1
    }

    /** The literal starting at [start] (a `"` or `"""`); its end is the offset after the closing quotes. */
    private fun string(source: String, start: Int): Literal {
        val raw = source.startsWith("\"\"\"", start)
        var i = start + if (raw) 3 else 1
        val parts = mutableListOf<Part>()
        val text = StringBuilder()
        fun flush() {
            if (text.isNotEmpty()) parts += Text(text.toString())
            text.clear()
        }
        while (true) {
            check(i < source.length) { "Unterminated string at offset $start" }
            val c = source[i]
            if (raw && source.startsWith("\"\"\"", i)) {
                var quotes = 0
                while (i + quotes < source.length && source[i + quotes] == '"') quotes++
                repeat(quotes - 3) { text.append('"') }
                flush()
                return Literal(start, i + quotes, parts)
            }
            if (!raw && c == '"') {
                flush()
                return Literal(start, i + 1, parts)
            }
            if (!raw && c == '\\') {
                val next = source[i + 1]
                if (next == 'u') {
                    text.append(source.substring(i + 2, i + 6).toInt(16).toChar())
                    i += 6
                } else {
                    text.append(
                        when (next) {
                            'n' -> '\n'
                            't' -> '\t'
                            'r' -> '\r'
                            'b' -> '\b'
                            else -> next
                        },
                    )
                    i += 2
                }
                continue
            }
            if (c == '$' && i + 1 < source.length && source[i + 1] == '{') {
                flush()
                val end = templateEnd(source, i + 2)
                parts += Template(source.substring(i + 2, end))
                i = end + 1
                continue
            }
            if (c == '$' && i + 1 < source.length && (source[i + 1].isLetter() || source[i + 1] == '_')) {
                flush()
                var end = i + 1
                while (end < source.length && (source[end].isLetterOrDigit() || source[end] == '_')) end++
                parts += Template(source.substring(i + 1, end))
                i = end
                continue
            }
            text.append(c)
            i++
        }
    }

    /** The offset of the `}` that closes a `${` template whose expression starts at [start]. */
    private fun templateEnd(source: String, start: Int): Int {
        var depth = 1
        var i = start
        while (i < source.length) {
            when {
                source[i] == '"' -> i = string(source, i).end
                source[i] == '\'' -> i = skipChar(source, i)
                source[i] == '{' -> {
                    depth++
                    i++
                }
                source[i] == '}' -> {
                    depth--
                    if (depth == 0) return i
                    i++
                }
                else -> i++
            }
        }
        error("Unterminated template at offset $start")
    }

    private const val MAX_DEPTH = 5
}
