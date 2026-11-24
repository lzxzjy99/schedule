package com.lzx21.schedule.tju

import com.lzx21.schedule.domain.importer.CourseImportPlan
import com.lzx21.schedule.domain.model.AppSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal enum class TjuStage { CONNECTING, SIGNING_IN, READING }
internal class TjuChallenge(val form: TjuForm, val image: ByteArray)

internal class TjuSchool(private val transport: TjuTransport = TjuHttp()) {
    private val courseUrl = "courseTableForStd!"
    private val selector = TjuEndpoints.school("dataQuery.action")

    suspend fun challenge(): TjuChallenge {
        val page = transport.get(TjuEndpoints.loginUrl)
        if (!TjuEndpoints.login(page.url)) throw TjuFailure(TjuProblem.LOGIN_PAGE)
        val form = TjuCas.challenge(page.text(), page.url)
        return TjuChallenge(form, captcha(form))
    }

    suspend fun captcha(form: TjuForm): ByteArray {
        val result = transport.get(form.imageUrl)
        val image = result.bytes
        // The official endpoint currently sends raw JPEG with Content-Type: text/plain.
        val jpeg = image.size in 4..128_000 && image[0] == 0xFF.toByte() &&
            image[1] == 0xD8.toByte() && image[2] == 0xFF.toByte()
        if (!TjuEndpoints.captcha(result.url) || !jpeg) throw TjuFailure(TjuProblem.CAPTCHA)
        return image
    }

    suspend fun import(
        challenge: TjuChallenge, account: String, password: String, code: String, settings: AppSettings,
        stage: (TjuStage) -> Unit,
    ): CourseImportPlan {
        stage(TjuStage.SIGNING_IN)
        val signedIn = transport.post(challenge.form.action, challenge.form.fields(account, password, code))
        if (!TjuEndpoints.isSchool(signedIn.url)) throw TjuFailure(TjuProblem.REJECTED)
        schoolPage(signedIn)

        stage(TjuStage.READING)
        // Initialize the course menu and selected teaching project in this session.
        schoolPage(transport.get(TjuEndpoints.school(courseUrl + "index.action?projectId=1")))
        val semester = TjuCourseParser.semesterId(schoolPage(transport.post(selector, mapOf("dataType" to "semesterCalendar"))), settings)
        val inner = schoolPage(transport.get(TjuEndpoints.school(courseUrl + "innerIndex.action?projectId=1")))
        val student = TjuCourseParser.studentId(inner)
        val timetable = schoolPage(transport.post(TjuEndpoints.school(courseUrl + "courseTable.action"), mapOf(
            "ignoreHead" to "1", "setting.kind" to "std", "startWeek" to "", "semester.id" to semester, "ids" to student
        )))
        return withContext(Dispatchers.Default) { TjuCourseParser.parse(timetable, settings) }
    }

    private fun schoolPage(response: TjuResponse): String {
        val text = response.text()
        if (!TjuEndpoints.isSchool(response.url) || text.contains("本次会话已经被过期")) throw TjuFailure(TjuProblem.SESSION)
        if (text.contains("只允许校内访问")) throw TjuFailure(TjuProblem.ACCESS)
        return text
    }
}
