package com.lzx21.schedule.tju

import androidx.lifecycle.ViewModelStore
import com.lzx21.schedule.domain.importer.CourseImportPlan
import com.lzx21.schedule.domain.importer.WeekPatternParser
import com.lzx21.schedule.domain.model.AppSettings
import com.lzx21.schedule.domain.model.RefreshOutcome
import com.lzx21.schedule.domain.model.RefreshStatus
import com.lzx21.schedule.domain.repository.*
import java.net.URI
import java.util.regex.PatternSyntaxException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test

/**
 * JVM tests use java.util.regex, but Android compiles Regex with ICU. ICU rejects a bare `}` (U_REGEX_RULE_SYNTAX),
 * so a pattern can pass every JVM test and still throw ExceptionInInitializerError on a phone the first time
 * TjuCourseParser is touched, which is right after a successful login.
 */
class TjuRegexPortabilityTest {
    @Test fun parserPatternsAvoidBareBracketsThatIcuRejects() {
        val patterns = listOf(TjuCourseParser::class.java, TjuCas::class.java, WeekPatternParser::class.java).flatMap { type ->
            type.declaredFields.filter { it.type == Regex::class.java }.map { field ->
                field.isAccessible = true
                type.simpleName + "." + field.name to (field.get(null) as Regex).pattern
            }
        }
        assertTrue("Parser patterns were not found", patterns.size >= 17)
        val offending = patterns.filter { (_, pattern) -> icuStrictProblem(pattern) != null }
            .map { (name, pattern) -> name + " @" + icuStrictProblem(pattern) }
        assertEquals(emptyList<String>(), offending)
    }

    @Test fun strictCheckerFlagsThe022StudentBranchPattern() {
        // Exact tail of the 0.2.2 pattern; Windows ICU4C reports U_REGEX_RULE_SYNTAX at the final brace.
        assertEquals(10, icuStrictProblem("""\{([^{}]*)}"""))
        assertNull(icuStrictProblem("""\{([^{}]*)\}"""))
        assertNull(icuStrictProblem("""(\d{4})-(\d{1,2})x{3,}"""))
        assertEquals(1, icuStrictProblem("""a{b"""))
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test fun parserErrorAfterLoginIsShownInsteadOfEndingTheProcess() = runBlocking {
        Dispatchers.setMain(Dispatchers.Unconfined)
        val store = ViewModelStore()
        try {
            val settings = AppSettings()
            val preferences = object : SettingsRepository {
                override val state = flowOf(settings)
                override val refreshStatus = flowOf(RefreshStatus())
                override suspend fun current() = settings
                override suspend fun save(settings: AppSettings) = SettingsSaveResult.SAVED
                override suspend fun recordRefresh(settings: AppSettings, outcome: RefreshOutcome, at: Long) = true
            }
            val timetable = object : TimetableRepository {
                override val state = MutableStateFlow<TimetableRead>(TimetableRead.Ready(null))
                override suspend fun replaceSchoolImport(plan: CourseImportPlan, expectedRevision: Long?, reviewedWarnings: Boolean) =
                    error("Nothing may be saved")
            }
            val checkpoints = mutableListOf<TjuImportCheckpoint>()
            val importer = TjuImportViewModel(preferences, timetable, { checkpoints.add(it) }) { TjuSchool(BrokenParserTransport()) }
            store.put("importer", importer)
            withTimeout(5_000) { importer.state.first { it.image != null } }
            importer.submit("synthetic", "synthetic", "AAAA")
            val failed = withTimeout(5_000) { importer.state.first { it.issue != null } }
            assertEquals(TjuProblem.FORMAT, failed.issue)
            assertEquals(TjuFormatPart.RULES, failed.formatPart)
            assertNull(failed.stage)
            assertNull(failed.preview)
            assertEquals(TjuImportCheckpoint.FAILED, checkpoints.last())
        } finally {
            store.clear()
            Dispatchers.resetMain()
        }
    }

    /** Signs in, then fails the way an ICU-incompatible parser pattern fails on Android. */
    private class BrokenParserTransport : TjuTransport {
        private val form = """
            <form id="loginForm" method="post" action="/cas/login">
              <input type="hidden" name="lt" value="LT-EXAMPLE-cas">
              <input type="hidden" name="execution" value="e1s1">
              <input type="hidden" name="_eventId" value="submit">
              <input type="text" name="code"><img id="codeImage" src="/cas/code">
            </form>
        """.trimIndent()

        override suspend fun get(url: URI): TjuResponse = when {
            TjuEndpoints.login(url) -> html(url, form)
            TjuEndpoints.captcha(url) -> TjuResponse(url, "text/plain", byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 1))
            url.path.endsWith("!index.action") -> html(url, "本科主修")
            else -> error("Unexpected GET")
        }

        override suspend fun post(url: URI, fields: Map<String, String>): TjuResponse = when {
            TjuEndpoints.login(url) -> html(TjuEndpoints.home, "教务首页")
            url.path.endsWith("/dataQuery.action") ->
                throw ExceptionInInitializerError(PatternSyntaxException("U_REGEX_RULE_SYNTAX", "}", 128))
            else -> error("Unexpected POST")
        }

        private fun html(url: URI, text: String) = TjuResponse(url, "text/html; charset=UTF-8", text.toByteArray())
    }
}

/** Returns the offset of a bare `{`, `}` or `]` outside a character class, or null when ICU-safe. */
internal fun icuStrictProblem(pattern: String): Int? {
    val interval = Regex("""\{\d+(?:,\d*)?}""")
    var i = 0
    var classDepth = 0
    while (i < pattern.length) {
        val c = pattern[i]
        when {
            c == '\\' -> { i += 2; continue }
            classDepth > 0 -> if (c == '[') classDepth++ else if (c == ']') classDepth--
            c == '[' -> {
                classDepth = 1
                if (pattern.getOrNull(i + 1) == '^') i++
            }
            c == '{' -> {
                val match = interval.matchAt(pattern, i) ?: return i
                i = match.range.last + 1
                continue
            }
            c == '}' || c == ']' -> return i
        }
        i++
    }
    return null
}
