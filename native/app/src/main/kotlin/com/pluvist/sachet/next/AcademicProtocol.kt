package com.pluvist.sachet.next

import androidx.compose.runtime.Immutable
import org.jsoup.Jsoup
import org.json.JSONObject
import org.json.JSONTokener
import java.net.URI
import java.time.LocalDate

@Immutable
data class AcademicForm(val choices:List<QueryChoice>,val notices:List<String> = emptyList())
@Immutable
data class ScheduleFormSelection(
    val selectedXnm:String,
    val selectedXqm:String,
    val xnmOptions:List<String>,
    val xqmOptions:List<String>,
    val xnmLabels:Map<String,String> = emptyMap(),
    val xqmLabels:Map<String,String> = emptyMap(),
)
@Immutable
data class AcademicCalendarTerm(
    val xnm:String?,
    val xqm:String?,
    val startDate:LocalDate,
    val endDate:LocalDate? = null,
)
@Immutable
data class ScheduleRefreshTarget(
    val xnm:String,
    val xqm:String,
    val semesterStartDate:LocalDate?,
)
class AcademicFailure(val reason:String,message:String):IllegalStateException(message)

/** The seven ZF modules have distinct forms; DOM names are not a universal API contract. */
object AcademicProtocol {
    fun checkAvailability(html:String) {
        if(!html.trimStart().startsWith('<'))return
        val text=Jsoup.parse(html).text()
        if(listOf("无功能权限","没有功能权限","您没有该功能权限").any{text.contains(it)})
            throw AcademicFailure("permission","教务系统未向当前账号开放此功能（无功能权限）")
        if(text.contains("系统运行异常"))throw AcademicFailure("server-error","教务系统运行异常，请稍后重试")
    }
    fun isLoginPage(html:String):Boolean {
        if(!html.contains("<form",ignoreCase=true))return false
        return Jsoup.parse(html).select("form").any { form ->
            form.select("input#yhm,input[name=yhm]").isNotEmpty() &&
                form.select("input#mm,input[name=mm]").isNotEmpty()
        }
    }
    fun form(feature:String,html:String):AcademicForm {
        checkAvailability(html)
        val doc=Jsoup.parse(html)
        fun choice(id:String,label:String,all:Boolean=false,default:String?=null):QueryChoice {
            val element=doc.getElementById(id) ?: throw AcademicFailure("missing-form","教务系统未返回${label}选项，请重试")
            val options=element.select("option[value]").map{it.attr("value") to it.text().trim()}.filter{it.second.isNotBlank()}.distinctBy{it.first}.toMutableList()
            if(all && options.none{it.first.isBlank()})options.add(0,"" to "全部")
            require(options.isNotEmpty()){ "${label}选项为空" }
            val selected=default ?: element.selectFirst("option[selected]")?.attr("value") ?: options.first().first
            return QueryChoice(id,label,options,selected)
        }
        val choices=when(feature) {
            "grades"->listOf(choice("xnm","学年",true),choice("xqm","学期",true))
            "exams"->listOf(choice("cx_xnm","学年",true),choice("cx_xqm","学期",true))
            "textbooks"->listOf(choice("xnm_cx","学年",true),choice("xqm_cx","学期",true))
            "gpa"->listOf(choice("qsXnxq","起始学期",true,""),choice("zzXnxq","截止学期",true,""),
                QueryChoice("xbx","课程属性",listOf("" to "全部","bx" to "必修","xx" to "选修"),""))
            "cultivation"->listOf(choice("nj_cx","年级",true),choice("jg_id","学院",true),choice("zyh_id_cx","专业",true))
            "classrooms"->listOf(choice("dm_cx","学年学期"),choice("xqh_id","校区"),choice("lh","教学楼",true),choice("cdlb_id","教室类型",true))
            else->error("不支持的教务查询")
        }
        val notices=if(feature=="grades")doc.select(".text-danger").map{it.text().trim()}.filter{it.isNotBlank() && it!="不合格的用红色标识，通过补考或重修及格的用蓝色标识"}.distinct()else emptyList()
        return AcademicForm(choices,notices)
    }
    fun rows(body:String):Pair<List<JSONObject>,Int> {
        checkAvailability(body)
        val root=runCatching{JSONObject(body)}.getOrElse {
            throw AcademicFailure("not-json","教务系统未返回查询数据，请稍后重试")
        }
        val items=root.optJSONArray("items") ?: throw AcademicFailure("missing-items","教务系统未返回记录列表，请稍后重试")
        val rows=(0 until items.length()).map { items.optJSONObject(it) ?: throw AcademicFailure("invalid-row","教务记录格式异常") }
        return rows to listOf("totalResult","totalCount","records").maxOf{root.optInt(it,rows.size)}
    }

    internal fun queryRows(
        parameters: Map<String, String>,
        request: (Map<String, String>) -> String,
    ): List<JSONObject> {
        fun readPages(query: Map<String, String>): List<JSONObject> {
            val result = mutableListOf<JSONObject>()
            for (page in 1..100) {
                val (records, total) = rows(request(query + (AcademicRequests.CURRENT_PAGE to page.toString())))
                result.addAll(records)
                if (result.size >= total) return result
                if (records.isEmpty()) throw AcademicFailure("incomplete", "教务记录未完整返回，请稍后重试")
            }
            error("记录数量过多，请缩小查询范围")
        }

        try {
            return readPages(parameters)
        } catch (failure: AcademicFailure) {
            if (failure.reason != "server-error" || parameters[AcademicRequests.SORT_NAME].isNullOrBlank()) throw failure
            // Restart at page 1 because the server's default order can move rows between pages.
            return readPages(parameters + (AcademicRequests.SORT_NAME to ""))
        }
    }

    fun transcriptUrl(body:String):String {
        val raw=body.trim()
        val decoded=if(raw.startsWith('"'))runCatching{JSONTokener(raw).nextValue() as String}.getOrElse{raw}else raw
        val path=decoded.substringBefore('#').trim()
        val uri=runCatching{URI("https://jw.xtu.edu.cn").resolve(path)}.getOrElse{throw AcademicFailure("pdf-url","成绩单下载地址无效")}
        require(uri.scheme=="https" && uri.host=="jw.xtu.edu.cn" && uri.port in listOf(-1,443) && uri.rawUserInfo==null &&
            uri.path.startsWith("/jwglxt/templete/scorePrint/") && uri.path.endsWith(".pdf",true) &&
            uri.normalize().path==uri.path && uri.path.split('/').none{it=="."||it==".."} && uri.rawQuery==null) { "成绩单下载地址无效" }
        return uri.toASCIIString()
    }

    private const val PRE_TERM_SWITCH_DAYS = 7L
    private const val STALE_CALENDAR_GRACE_WEEKS = 3L
    private const val FALL_TERM_MAX_WEEKS = 21L

    fun parseScheduleForm(html:String):ScheduleFormSelection {
        checkAvailability(html)
        val doc=Jsoup.parse(html)
        fun parseSelect(id:String,label:String):Triple<List<String>,String,Map<String,String>> {
            val select=doc.selectFirst("select#$id") ?: error("无法读取当前$label")
            val labelMap=linkedMapOf<String,String>()
            val options=select.select("option[value]")
                .mapNotNull { option ->
                    val value=option.attr("value").trim()
                    if (value.isBlank()) null else {
                        val text=option.text().trim().ifBlank { value }
                        labelMap.putIfAbsent(value,text)
                        value
                    }
                }
                .distinct()
            val selected=select.selectFirst("option[selected]")?.attr("value")?.trim()?.takeIf { it.isNotBlank() }
                ?: options.firstOrNull()
                ?: error("无法读取当前$label")
            val normalizedOptions=if (selected in options) options else listOf(selected) + options
            labelMap.putIfAbsent(selected,selected)
            return Triple(normalizedOptions,selected,labelMap.toMap())
        }
        val (xnmOptions,selectedXnm,xnmLabels)=parseSelect("xnm","学年")
        val (xqmOptions,selectedXqm,xqmLabels)=parseSelect("xqm","学期")
        return ScheduleFormSelection(selectedXnm,selectedXqm,xnmOptions,xqmOptions,xnmLabels,xqmLabels)
    }

    fun experimentScheduleParameters(
        xnm:String,
        xqm:String,
        nowMillis:Long = System.currentTimeMillis(),
    ):Map<String,String> = linkedMapOf(
        "xnm" to xnm,
        "xqm" to xqm,
        "kzlx" to "ck",
        "xsdm" to "",
        "kclbdm" to "",
        "kclxdm" to "",
        "_search" to "false",
        "nd" to nowMillis.toString(),
        "queryModel.showCount" to "1000",
        "queryModel.currentPage" to "1",
        "queryModel.sortName" to "",
        "queryModel.sortOrder" to "asc",
        "time" to "0",
    )

    fun parseCalendarTerm(html:String):AcademicCalendarTerm? {
        val text=Jsoup.parse(html).text()
        val fullMatch=Regex("""(\d{4})-\d{4}\s*学年\s*([123一二三])\s*学期\s*[（(](\d{4}-\d{2}-\d{2})(?:\s*至\s*(\d{4}-\d{2}-\d{2}))?[）)]""").find(text)
        if (fullMatch != null) {
            val xnm=fullMatch.groupValues[1]
            val xqm=when (fullMatch.groupValues[2]) {
                "1","一" -> "3"
                "2","二" -> "12"
                "3","三" -> "16"
                else -> null
            }
            val start=runCatching { LocalDate.parse(fullMatch.groupValues[3]) }.getOrNull()
            val end=fullMatch.groupValues[4].takeIf { it.isNotBlank() }?.let { raw ->
                runCatching { LocalDate.parse(raw) }.getOrNull()
            }
            if (start != null) {
                return AcademicCalendarTerm(xnm,xqm,start,end)
            }
        }
        val startOnly=Regex("""学期\s*[（(](\d{4}-\d{2}-\d{2})\s*至""").find(text)?.groupValues?.get(1)
            ?.let { raw -> runCatching { LocalDate.parse(raw) }.getOrNull() }
        return startOnly?.let { AcademicCalendarTerm(null,null,it,null) }
    }

    fun parseCachedScheduleTerm(body:String):Pair<String,String>? = runCatching {
        cachedScheduleTerm(JSONObject(body))
    }.getOrNull()

    internal fun cachedScheduleTerm(root: JSONObject): Pair<String, String>? {
        val xsxx=root.optJSONObject("xsxx") ?: return null
        val xnm=xsxx.optString("XNM").trim().takeIf { it.matches(Regex("""\d{4}""")) }
            ?: xsxx.optString("XNMC").trim().substringBefore('-').takeIf { it.matches(Regex("""\d{4}""")) }
            ?: return null
        val rawXqm=xsxx.optString("XQM").trim()
        val xqm=when {
            rawXqm in setOf("3","12","16") -> rawXqm
            else -> when (xsxx.optString("XQMMC").trim()) {
                "1" -> "3"
                "2" -> "12"
                "3" -> "16"
                else -> return null
            }
        }
        return xnm to xqm
    }

    /**
     * Prevents ZhengFang JWXT's Jan 1st default form flip (`xqm="12"`) from overwriting the
     * ongoing first-semester schedule before the second semester actually starts.
     */
    fun resolveScheduleRefreshTarget(
        form:ScheduleFormSelection,
        calendar:AcademicCalendarTerm?,
        cachedTerm:Pair<String,String>? = null,
        cachedStartDate:LocalDate? = null,
        today:LocalDate = LocalDate.now(),
    ):ScheduleRefreshTarget {
        fun canSelect(xnm:String,xqm:String) = xnm in form.xnmOptions && xqm in form.xqmOptions
        fun termRank(xqm:String) = when (xqm) {
            "3" -> 1
            "12" -> 2
            "16" -> 3
            else -> 0
        }
        fun isFormNewerThan(xnm:String,xqm:String):Boolean {
            val formYear=form.selectedXnm.toIntOrNull()
            val calYear=xnm.toIntOrNull()
            return if (formYear != null && calYear != null && formYear != calYear) {
                formYear > calYear
            } else {
                form.selectedXnm == xnm && termRank(form.selectedXqm) > termRank(xqm)
            }
        }
        fun calendarMatchesSelection(xnm:String,xqm:String):Boolean =
            calendar != null &&
                (calendar.xnm == null || calendar.xnm == xnm) &&
                (calendar.xqm == null || calendar.xqm == xqm)
        fun januarySafeFirstTermXnm(preferredXnm:String):String {
            val prevYear=(today.year - 1).toString()
            val preferredYear=preferredXnm.toIntOrNull()
            return if (today.monthValue == 1 && preferredYear != null && preferredYear >= today.year && prevYear in form.xnmOptions) {
                prevYear
            } else {
                preferredXnm
            }
        }

        if (calendar != null && calendar.xnm != null && calendar.xqm != null) {
            val staleCalendar=calendar.endDate != null &&
                today.isAfter(calendar.endDate.plusWeeks(STALE_CALENDAR_GRACE_WEEKS)) &&
                isFormNewerThan(calendar.xnm,calendar.xqm) &&
                !(today.monthValue == 1 && form.selectedXqm == "12")
            if (!staleCalendar) {
                if (calendar.xqm == "3" && canSelect(calendar.xnm,"3")) {
                    return ScheduleRefreshTarget(calendar.xnm,"3",calendar.startDate)
                }
                if (calendar.xqm == "12") {
                    if (today.isBefore(calendar.startDate.minusDays(PRE_TERM_SWITCH_DAYS))) {
                        val fallbackXnm=januarySafeFirstTermXnm(calendar.xnm)
                        if (canSelect(fallbackXnm,"3")) {
                            return ScheduleRefreshTarget(fallbackXnm,"3",null)
                        }
                    } else if (canSelect(calendar.xnm,"12")) {
                        return ScheduleRefreshTarget(calendar.xnm,"12",calendar.startDate)
                    }
                }
                if (calendar.xqm == "16") {
                    if (today.isBefore(calendar.startDate.minusDays(PRE_TERM_SWITCH_DAYS))) {
                        if (canSelect(calendar.xnm,"12")) {
                            return ScheduleRefreshTarget(calendar.xnm,"12",null)
                        }
                    } else if (canSelect(calendar.xnm,"16")) {
                        return ScheduleRefreshTarget(calendar.xnm,"16",calendar.startDate)
                    }
                }
            }
        }

        if (calendar != null && form.selectedXqm == "12" && today.isBefore(calendar.startDate.minusDays(PRE_TERM_SWITCH_DAYS))) {
            val fallbackXnm=januarySafeFirstTermXnm(form.selectedXnm)
            if (canSelect(fallbackXnm,"3")) {
                return ScheduleRefreshTarget(fallbackXnm,"3",null)
            }
        }

        if (today.monthValue == 1) {
            val safeXnm=januarySafeFirstTermXnm(form.selectedXnm)
            if (form.selectedXqm == "12" && canSelect(safeXnm,"3")) {
                return ScheduleRefreshTarget(safeXnm,"3",null)
            }
            if (safeXnm != form.selectedXnm && canSelect(safeXnm,form.selectedXqm)) {
                return ScheduleRefreshTarget(safeXnm,form.selectedXqm,null)
            }
        }

        if (form.selectedXqm == "12" &&
            cachedTerm?.second == "3" &&
            cachedStartDate != null &&
            cachedStartDate.monthValue in 8..10 &&
            today.isBefore(cachedStartDate.plusWeeks(FALL_TERM_MAX_WEEKS)) &&
            canSelect(cachedTerm.first,"3")
        ) {
            return ScheduleRefreshTarget(cachedTerm.first,"3",null)
        }

        val matchedStartDate=if (calendarMatchesSelection(form.selectedXnm,form.selectedXqm)) {
            calendar?.startDate
        } else {
            null
        }
        return ScheduleRefreshTarget(form.selectedXnm,form.selectedXqm,matchedStartDate)
    }
}
