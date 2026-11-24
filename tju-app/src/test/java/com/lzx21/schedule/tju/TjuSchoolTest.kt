package com.lzx21.schedule.tju

import androidx.lifecycle.ViewModelStore
import com.lzx21.schedule.domain.importer.CourseImportPlan
import com.lzx21.schedule.domain.model.AppSettings
import com.lzx21.schedule.domain.model.RefreshOutcome
import com.lzx21.schedule.domain.model.RefreshStatus
import com.lzx21.schedule.domain.model.SavedTimetable
import com.lzx21.schedule.domain.repository.*
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import java.net.URI
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class TjuSchoolTest {
    private val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 1)
    private val settings = AppSettings()
    private val calendar = """[{id:71,schoolYear:"2025-2026",name:"2"},{id:81,schoolYear:"2026-2027",name:"1"}]"""
    private val course = """
        <script>
        var actTeachers = [{id:1, name:"示例教师", lab:false}];
        activity = new TaskActivity(actTeacherId.join(','), actTeacherName.join(','), "25(MATH01.01)", "离散数学", "5", "北洋园 A201", "010101", null);
        index = 0 * unitCount + 0;
        table0.activities[index][0] = activity;
        index = 0 * unitCount + 1;
        index = 0 * unitCount + 3;
        index = 6 * unitCount + 11;
        table0.fillTable();
        </script>
    """.trimIndent()
    private val studentIndex = """
        <script>
        function searchTable() {
            if (jQuery("#courseTableType").val() == "std") {
                bg.form.addInput(form, "ids", "234");
            } else {
                bg.form.addInput(form, "ids", "876,543");
            }
            bg.form.submit(form, "courseTableForStd!courseTable.action", "contentDiv");
        }
        </script>
    """.trimIndent()
    private val form = """
        <form id="loginForm" method="post" action="/cas/login">
          <input type="hidden" name="lt" value="LT-EXAMPLE-cas">
          <input type="hidden" name="execution" value="e1s1">
          <input type="hidden" name="_eventId" value="submit">
          <input type="text" name="code"><img id="codeImage" src="/cas/code">
        </form>
    """.trimIndent()

    @Test fun encodingMatchesOfficialJavascriptWithSyntheticInputs() {
        assertEquals("39644174795FB4D0", TjuCas.encode("abc"))
        assertEquals("A9CF2704230383D1", TjuCas.encode("abcd"))
        assertEquals("B64F00223CBEEDB31B8C9DF1E4B9510139FB64E385404F00", TjuCas.encode("天大A😀LT-2"))
    }

    @Test fun formAcceptsSchoolOnlyAndDoesNotSubmitPlainPassword() {
        val parsed = TjuCas.challenge(form, TjuEndpoints.loginUrl)
        val fields = parsed.fields("1234567890", "test", "ABCD")
        assertEquals("C1BB5938DF9F2190B89172CB54C8C33AA844D96E8A3AEAAE85E771BC7A5141285308414695D24767AD7BEF9D9CAF649F8AB35967D5AA0BA7", fields["rsa"])
        assertEquals(setOf("code", "ul", "pl", "lt", "rsa", "execution", "_eventId"), fields.keys)
        assertFalse("test" in fields.values)
        assertThrows(TjuFailure::class.java) { TjuCas.challenge(form.replace("action=\"/cas/login\"", "action=\"https://example.com/cas/login\""), TjuEndpoints.loginUrl) }
        assertThrows(TjuFailure::class.java) { TjuCas.challenge(form.replace("src=\"/cas/code\"", "src=\"https://example.com/cas/code\""), TjuEndpoints.loginUrl) }
        assertFalse(TjuEndpoints.allowed(URI("https://classes.tju.edu.cn.example.org/eams/homeExt.action")))
        assertFalse(TjuEndpoints.allowed(URI("http://classes.tju.edu.cn/eams/homeExt.action")))
    }

    @Test fun extractsWeekMaskSlotsAndRoomWithoutCollapsingGaps() {
        val plan = TjuCourseParser.parse(course, settings)
        assertTrue(plan.isValidForSave())
        assertEquals("离散数学", plan.courses.single().name)
        assertEquals("MATH01.01", plan.courses.single().code)
        assertEquals(listOf(Triple(1, 1, 2), Triple(1, 4, 4), Triple(7, 12, 12)),
            plan.meetings.map { Triple(it.weekday, it.firstPeriod, it.lastPeriod) })
        assertTrue(plan.meetings.all { it.weeks == setOf(1, 3, 5) && it.location == "北洋园 A201" && it.teacher == "示例教师" })
        assertEquals(plan.meetings.map { it.id }, TjuCourseParser.parse(course, settings).meetings.map { it.id })
    }

    @Test fun parsesRealisticEamsActivityBlockWithAssistantBoilerplateAnd53WeekMask() {
        val eamsPage = """
            <html><body><script>
            var unitCount = 12;
            var teachers = [{id:6484, name:"张老师", lab:false}, {id:7357, name:"李老师", lab:false}];
            var actTeachers = [{id:7357, name:"李老师", lab:false}];
            var assistant = _.filter(actTeachers, function(actTeacher) {
                return (_.where(teachers, {id: actTeacher.id, name: actTeacher.name, lab: actTeacher.lab}).length == 0) && (actTeacher.lab == true);
            });
            var assistantName = "";
            if (assistant.length > 0) {
                assistantName = assistant[0].name;
                actTeachers = _.reject(actTeachers, function(actTeacher) {
                    return _.where(assistant, {id: actTeacher.id}).length > 0;
                });
            }
            var actTeacherId = [];
            var actTeacherName = [];
            for (var i = 0; i < actTeachers.length; i++) {
                actTeacherId.push(actTeachers[i].id);
                actTeacherName.push(actTeachers[i].name);
            }
            activity = new TaskActivity(actTeacherId.join(','), actTeacherName.join(','), "13015(02365)", "高等数学", "8866", "45教学楼B201", "01111000000000000000000000000000000000000000000000000", null, "", assistantName, "", "", "");
            index = 2 * unitCount + 0;
            table0.activities[index][table0.activities[index].length] = activity;
            index = 2 * unitCount + 1;
            table0.activities[index][table0.activities[index].length] = activity;
            table0.fillTable(1, 0, true);
            </script></body></html>
        """.trimIndent()
        val plan = TjuCourseParser.parse(eamsPage, settings)
        assertTrue(plan.isValidForSave())
        assertEquals("高等数学", plan.courses.single().name)
        assertEquals("02365", plan.courses.single().code)
        val rule = plan.meetings.single()
        assertEquals("李老师", rule.teacher)
        assertEquals(3, rule.weekday)
        assertEquals(1, rule.firstPeriod)
        assertEquals(2, rule.lastPeriod)
        assertEquals(setOf(1, 2, 3, 4), rule.weeks)
        assertEquals("45教学楼B201", rule.location)
    }

    @Test fun unknownSemesterEmptyOrPartiallyUnrecognizedPageCannotProduceAnImport() {
        assertEquals("81", TjuCourseParser.semesterId(calendar, settings))
        assertThrows(TjuFailure::class.java) { TjuCourseParser.semesterId(calendar, settings.copy(term = 2)) }
        assertThrows(TjuFailure::class.java) { TjuCourseParser.semesterId(calendar + calendar.replace("id:81", "id:82"), settings) }
        for (html in listOf("<script>fillTable();</script>", course.replace("6 * unitCount + 11", "6 * unitCount + 12"),
            course.replace("0 * unitCount + 3", "unknownDay * unitCount + 3"), course.replace("010101", "000000"),
            course.replace("<script>", "<script>var unitCount = 13;"), course.replace("table0.fillTable()", "other = new TaskActivity(); table0.fillTable()"))) {
            assertThrows(TjuFailure::class.java) { TjuCourseParser.parse(html, settings) }
        }
    }

    @Test fun studentBranchWinsWhileAmbiguousOrUnknownIdsStayBlocked() {
        assertEquals("234", TjuCourseParser.studentId(studentIndex))
        val alternate = studentIndex.replace("jQuery", 36.toChar().toString()).replace("==", "===")
            .replace("234", "234, 235")
        assertEquals("234,235", TjuCourseParser.studentId(alternate))
        assertEquals("234", TjuCourseParser.studentId("""bg.form.addInput(form, "ids", "234");"""))
        val mixed = """bg.form.addInput(form, "ids", "234"); bg.form.addInput(form, "ids", "876");"""
        for (html in listOf(mixed, studentIndex.replace("== \"std\"", "!= \"std\""),
            studentIndex.replace("bg.form.addInput(form, \"ids\", \"234\");", ""))) {
            val failure = assertThrows(TjuFailure::class.java) { TjuCourseParser.studentId(html) }
            assertEquals(TjuFormatPart.STUDENT, failure.formatPart)
        }
    }

    @Test fun longSchoolFieldFailsWithCourseIssueRatherThanThrowingAnError() {
        val response = course.replace("离散数学", "课程".repeat(10_000))
        val failure = assertThrows(TjuFailure::class.java) { TjuCourseParser.parse(response, settings) }
        assertEquals(TjuFormatPart.COURSE, failure.formatPart)
    }

    @Test fun courseFormatReportsOnlyTheFailingStep() {
        val cases = listOf(
            "" to TjuFormatPart.TABLE,
            course.replace("\"离散数学\"", "unknownField") to TjuFormatPart.COURSE,
            course.replace("010101", "000000") to TjuFormatPart.WEEKS,
            course.replace("6 * unitCount + 11", "6 * unitCount + 12") to TjuFormatPart.SLOTS,
        )
        for ((html, expected) in cases) {
            val failure = assertThrows(TjuFailure::class.java) { TjuCourseParser.parse(html, settings) }
            assertEquals(expected, failure.formatPart)
            assertEquals("FORMAT", failure.message)
        }
    }

    @Test fun sessionUsesManualCodeAndSelectedTermThenReadsMatchedCourse() = runTest {
        val transport = FakeTransport()
        val school = TjuSchool(transport)
        val challenge = school.challenge()
        assertArrayEquals(jpeg, challenge.image)
        val stages = mutableListOf<TjuStage>()
        val plan = school.import(challenge, "1234567890", "test", "ABCD", settings, stages::add)
        assertEquals(listOf(TjuStage.SIGNING_IN, TjuStage.READING), stages)
        assertEquals("ABCD", transport.loginFields["code"])
        assertEquals("81", transport.courseFields["semester.id"])
        assertEquals("234", transport.courseFields["ids"])
        assertEquals(3, plan.meetings.size)
    }

    @Test fun rejectedAuthenticationStopsBeforeCourseRequests() = runTest {
        val transport = FakeTransport(reject = true)
        val school = TjuSchool(transport)
        val challenge = school.challenge()
        try {
            school.import(challenge, "1234567890", "test", "ABCD", settings) {}
            fail("Rejected authentication cannot generate a plan")
        } catch (e: TjuFailure) {
            assertEquals(TjuProblem.REJECTED, e.problem)
        }
        assertEquals(emptyMap<String, String>(), transport.courseFields)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test fun importerRequiresExplicitSaveAndOffersTheClosestWeekWithCourses() = runBlocking {
        Dispatchers.setMain(Dispatchers.Unconfined)
        val store = ViewModelStore()
        try {
            val preferences = object : SettingsRepository {
                override val state = flowOf(settings)
                override val refreshStatus = flowOf(RefreshStatus())
                override suspend fun current() = settings
                override suspend fun save(settings: AppSettings) = SettingsSaveResult.SAVED
                override suspend fun recordRefresh(settings: AppSettings, outcome: RefreshOutcome, at: Long) = true
            }
            val written = MutableStateFlow<TimetableRead>(TimetableRead.Ready(null))
            val timetable = object : TimetableRepository {
                override val state = written
                override suspend fun replaceSchoolImport(plan: CourseImportPlan, expectedRevision: Long?, reviewedWarnings: Boolean): ImportSaveResult {
                    assertNull(expectedRevision)
                    written.value = TimetableRead.Ready(SavedTimetable(plan.semester, plan.courses, plan.meetings, 1))
                    return ImportSaveResult.SAVED
                }
            }
            val checkpoints = mutableListOf<TjuImportCheckpoint>()
            val transport = FakeTransport()
            val importer = TjuImportViewModel(preferences, timetable, { checkpoints.add(it) }) { TjuSchool(transport) }
            store.put("importer", importer)
            withTimeout(5_000) { importer.state.first { it.image != null } }
            importer.submit(" synthetic ", " synthetic \t", " AAAA ")
            val preview = requireNotNull(withTimeout(5_000) { importer.state.first { it.preview != null }.preview })
            assertEquals(3, preview.plan.meetings.size)
            assertEquals("9", transport.loginFields["ul"])
            assertEquals("12", transport.loginFields["pl"])
            assertEquals("AAAA", transport.loginFields["code"])
            assertEquals(TjuCas.encode("synthetic" + " synthetic \t" + "LT-EXAMPLE-cas"), transport.loginFields["rsa"])
            assertEquals(5, preview.weekToShow(LocalDate.of(2026, 11, 18)))
            assertNull((written.value as TimetableRead.Ready).value)
            importer.save(false)
            withTimeout(5_000) { importer.state.first { it.saved } }
            assertEquals(preview.plan.meetings, (written.value as TimetableRead.Ready).value?.meetings)
            assertEquals(listOf(TjuImportCheckpoint.AUTHENTICATING, TjuImportCheckpoint.READING,
                TjuImportCheckpoint.REVIEW, TjuImportCheckpoint.SAVING, TjuImportCheckpoint.SAVED), checkpoints)
        } finally {
            store.clear()
            Dispatchers.resetMain()
        }
    }

    @Test fun passwordWhitespaceReachesSchoolEncodingUnmodified() = runTest {
        val transport = FakeTransport()
        val school = TjuSchool(transport)
        val password = " test \t"
        school.import(school.challenge(), "synthetic", password, "AAAA", settings) {}
        assertEquals(password.length.toString(), transport.loginFields["pl"])
        assertEquals(TjuCas.encode("synthetic" + password + "LT-EXAMPLE-cas"), transport.loginFields["rsa"])
        assertNotEquals(TjuCas.encode("synthetic" + password.trim() + "LT-EXAMPLE-cas"), transport.loginFields["rsa"])
    }

    private inner class FakeTransport(private val reject: Boolean = false) : TjuTransport {
        var loginFields = emptyMap<String, String>()
        var courseFields = emptyMap<String, String>()

        override suspend fun get(url: URI): TjuResponse = when {
            TjuEndpoints.login(url) -> html(url, form)
            TjuEndpoints.captcha(url) -> TjuResponse(url, "text/plain", jpeg)
            url.path.endsWith("!index.action") -> html(url, "本科主修")
            url.path.endsWith("!innerIndex.action") -> html(url, studentIndex)
            else -> error("Unexpected GET")
        }

        override suspend fun post(url: URI, fields: Map<String, String>): TjuResponse = when {
            TjuEndpoints.login(url) -> {
                loginFields = fields
                if (reject) html(url, form) else html(TjuEndpoints.home, "教务首页")
            }
            url.path.endsWith("/dataQuery.action") -> {
                assertEquals(mapOf("dataType" to "semesterCalendar"), fields)
                html(url, calendar)
            }
            url.path.endsWith("!courseTable.action") -> {
                courseFields = fields
                html(url, course)
            }
            else -> error("Unexpected POST")
        }

        private fun html(url: URI, text: String) = TjuResponse(url, "text/html; charset=UTF-8", text.toByteArray())
    }
}
