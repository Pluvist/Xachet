package com.pluvist.sachet.next

import android.content.Context
import android.util.AtomicFile
import android.util.Base64
import androidx.compose.runtime.Immutable
import com.it_nomads.fluttersecurestorage.FlutterSecureStorage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.jsoup.Jsoup
import org.json.JSONObject
import org.json.JSONArray
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.math.BigInteger
import java.security.KeyFactory
import java.security.spec.RSAPublicKeySpec
import javax.crypto.Cipher
import java.time.*

class SessionExpired : IllegalStateException("登录状态已过期")
@Immutable
data class Account(val name:String="",val studentID:String="",val cookie:String="",val password:String="") {
    fun json()=JSONObject().put("name",name).put("studentID",studentID).put("cookie",cookie).put("password",password)
}

/** Uses the original MIT secure-storage implementation, without a Flutter engine. */
class AccountStore(context: Context) {
    private val secure = FlutterSecureStorage(context.applicationContext)
    @Synchronized fun read(): Account {
        fun field(name:String)=secure.read(secure.addPrefixToKey(name)).orEmpty()
        val snapshot=field("sessionZF")
        if(snapshot.isNotBlank()) {
            val obj=JSONObject(snapshot)
            fun text(k:String)=if(obj.isNull(k)) "" else obj.optString(k)
            return Account(text("name"),text("studentID"),text("cookie"),text("password"))
        }
        return Account(field("nameZF"),field("studentIDZF"),field("cookieZF"),field("passwordZF"))
    }
    @Synchronized fun save(value:Account) { secure.write(secure.addPrefixToKey("sessionZF"),value.json().toString()) }
    @Synchronized fun logout() { save(Account()); listOf("nameZF","studentIDZF","cookieZF","passwordZF").forEach { secure.delete(secure.addPrefixToKey(it)) } }
}

data class HttpResult(val status:Int,val body:String,val headers:Map<String?,List<String>>)
class AcademicHttp {
    private fun referer(path:String):String {
        if(path.startsWith("kbcx/") || path.startsWith("xssygl/")) return "kbcx/xskbcx_cxXskbcxIndex.html?gnmkdm=N2151&layout=default"
        val feature=QueryFeature.all.firstOrNull{path.substringBefore('/').let{prefix->it.index.startsWith("$prefix/")}}
        return feature?.index ?: if(path.startsWith("bysxxcx/"))"bysxxcx/xscjzbdy_cxXscjzbdyIndex.html?gnmkdm=N558020&layout=default" else "xtgl/index_initMenu.html"
    }
    companion object { const val BASE="https://jw.xtu.edu.cn/jwglxt/" }
    fun request(path:String,cookie:String="",form:Map<String,String>?=null,timeoutMillis:Int=30_000):HttpResult {
        val url=URL(BASE+path)
        val connection=(url.openConnection() as HttpURLConnection).apply {
            instanceFollowRedirects=false; connectTimeout=10_000; readTimeout=timeoutMillis; useCaches=false
            setRequestProperty("Cookie",cookie); setRequestProperty("User-Agent","Mozilla/5.0 Firefox/140.0")
            setRequestProperty("Referer",BASE+referer(path))
            setRequestProperty("Origin","https://jw.xtu.edu.cn")
            setRequestProperty("Accept",if(form==null) "text/html,application/json;q=0.9,*/*;q=0.8" else "application/json, text/javascript, */*; q=0.01")
            if(form!=null) {
                requestMethod="POST"; doOutput=true
                setRequestProperty("Content-Type","application/x-www-form-urlencoded;charset=utf-8")
                setRequestProperty("X-Requested-With","XMLHttpRequest")
                outputStream.use { stream -> stream.write(form.entries.joinToString("&") { (k,v)-> "${URLEncoder.encode(k,"UTF-8")}=${URLEncoder.encode(v,"UTF-8")}" }.toByteArray()) }
            }
        }
        try {
            val code=connection.responseCode
            val body=(if(code>=400) connection.errorStream else connection.inputStream)?.bufferedReader()?.use{it.readText()}.orEmpty()
            AcademicDiagnostics.observe(path,code,body)
            return HttpResult(code,body,connection.headerFields)
        } finally { connection.disconnect() }
    }
    fun authenticated(path:String,cookie:String,form:Map<String,String>?=null,timeoutMillis:Int=30_000):String {
        val response=request(path,cookie,form,timeoutMillis)
        if(response.status in listOf(301,302,303,307,308,401,901) || AcademicProtocol.isLoginPage(response.body)) throw SessionExpired()
        AcademicProtocol.checkAvailability(response.body)
        check(response.status==200) { "教务系统请求失败（${response.status}）" }
        return response.body
    }
    fun verifyProfile(cookie:String):Account {
        val jar=linkedMapOf<String,String>()
        cookie.split(';').forEach{part->val pair=part.trim().split('=',limit=2);if(pair.size==2)jar[pair[0]]=pair[1]}
        var path="xtgl/index_cxYhxxIndex.html?xt=jw&localeKey=zh_CN&gnmkdm=index"
        repeat(6){
            val response=request(path,jar.entries.joinToString("; "){"${it.key}=${it.value}"})
            response.headers.filterKeys{it.equals("Set-Cookie",true)}.values.flatten().forEach{line->
                val pair=line.substringBefore(';').split('=',limit=2)
                if(pair.size==2&&pair[0] in setOf("JSESSIONID","route"))jar[pair[0]]=pair[1]
            }
            if(response.status in listOf(301,302,303,307,308)) {
                val location=response.headers.entries.firstOrNull{it.key.equals("Location",true)}?.value?.firstOrNull()?:error("教务跳转地址为空")
                val target=URL(URL(BASE+path),location)
                require(target.protocol=="https"&&target.host=="jw.xtu.edu.cn"&&target.port in listOf(-1,443)&&target.userInfo==null&&target.path.startsWith("/jwglxt/")){"教务跳转地址无效"}
                if(target.path.contains("login",true))throw SessionExpired()
                path=target.toString().removePrefix(BASE)
            } else {
                check(response.status==200){"验证登录失败（${response.status}）"}
                val document=Jsoup.parse(response.body)
                if(document.select("input#yhm,input[name=yhm]").isNotEmpty())throw SessionExpired()
                val name=document.selectFirst(".media-heading")?.text()?.substringBefore(' ').orEmpty()
                check(name.isNotBlank()){ "未能确认教务登录状态" }
                return Account(name=name,cookie=jar.entries.joinToString("; "){"${it.key}=${it.value}"})
            }
        }
        error("验证登录跳转次数过多")
    }
    fun login(username:String,password:String):Account {
        val jar=linkedMapOf<String,String>()
        fun cookie()=jar.entries.joinToString("; "){"${it.key}=${it.value}"}
        fun send(path:String,form:Map<String,String>?=null):HttpResult {
            val response=request(path,cookie(),form)
            response.headers.filterKeys { it.equals("Set-Cookie",true) }.values.flatten().forEach {
                val pair=it.substringBefore(';').split('=',limit=2)
                if(pair.size==2 && pair[0] in setOf("JSESSIONID","route")) jar[pair[0]]=pair[1]
            }
            return response
        }
        var response=send("xtgl/login_slogin.html")
        repeat(6) {
            if(response.status in listOf(301,302,303,307,308)) {
                val location=response.headers.entries.firstOrNull { it.key.equals("Location",true) }?.value?.firstOrNull() ?: error("登录跳转地址为空")
                val target=URL(URL(BASE),location)
                require(target.protocol=="https" && target.host=="jw.xtu.edu.cn" && target.path.startsWith("/jwglxt/")) { "教务系统跳转地址无效" }
                response=send(target.toString().removePrefix(BASE))
            }
        }
        check(response.status==200) { "无法打开登录页" }
        val token=Jsoup.parse(response.body).getElementById("csrftoken")?.attr("value") ?: error("未读取到登录令牌")
        val publicKey=JSONObject(send("xtgl/login_getPublicKey.html?time=${System.currentTimeMillis()}").body)
        val key=KeyFactory.getInstance("RSA").generatePublic(RSAPublicKeySpec(
            BigInteger(1,Base64.decode(publicKey.getString("modulus"),Base64.DEFAULT)),
            BigInteger(1,Base64.decode(publicKey.getString("exponent"),Base64.DEFAULT))))
        val cipher=Cipher.getInstance("RSA/ECB/PKCS1Padding").apply { init(Cipher.ENCRYPT_MODE,key) }
        val encoded=Base64.encodeToString(cipher.doFinal(password.toByteArray()),Base64.NO_WRAP)
        val result=send("xtgl/login_slogin.html",mapOf("csrftoken" to token,"yhm" to username,"mm" to encoded))
        val error=Jsoup.parse(result.body).getElementById("tips")?.text().orEmpty()
        check(error.isBlank()) { error }
        check(jar["JSESSIONID"].orEmpty().isNotBlank()){ "未能保留教务会话" }
        return verifyProfile(cookie()).copy(studentID=username,password=password)
    }
}

@Immutable
data class QueryFeature(val key:String,val title:String,val index:String,val query:String) {
    companion object {
        val all=listOf(
            QueryFeature("grades","成绩查询","cjcx/cjcx_cxDgXscj.html?gnmkdm=N305005&layout=default","cjcx/cjcx_cxXsgrcj.html?doType=query&gnmkdm=N305005"),
            QueryFeature("exams","考试时间","kwgl/kscx_cxXsksxxIndex.html?gnmkdm=N358105&layout=default","kwgl/kscx_cxXsksxxIndex.html?doType=query&gnmkdm=N358105"),
            QueryFeature("gpa","绩点排名","cjpmtj/cjpmtj_cxPjxfjdpmtjIndex.html?gnmkdm=N309104&layout=default","cjpmtj/cjpmtj_cxPjxfjdpmtjIndex.html?doType=query&gnmkdm=N309104"),
            QueryFeature("textbooks","教材预订","jcydgl/xsjcyd_cxXsjcydIndex.html?gnmkdm=N253545&layout=default","jcydgl/xsjcyd_cxXsjcydIndex.html?gnmkdm=N253545"),
            QueryFeature("classrooms","空闲教室","cdjy/cdjy_cxKxcdlb.html?gnmkdm=N2155&layout=default","cdjy/cdjy_cxKxcdlb.html?doType=query&gnmkdm=N2155"),
            QueryFeature("cultivation","培养方案","jxzxjhgl/jxzxjhck_cxJxzxjhckIndex.html?gnmkdm=N153540&layout=default","jxzxjhgl/jxzxjhck_cxJxzxjhckIndex.html?doType=query&gnmkdm=N153540"))
    }
}
@Immutable
data class QueryChoice(val key:String,val label:String,val values:List<Pair<String,String>>,val selected:String)
@Immutable
data class CachedQuery(val parameters:Map<String,String>,val rows:List<JSONObject>,val savedAt:Long)
@Immutable
data class ManagedDataFile(val path:String,val name:String,val kind:String,val bytes:Long)
@Immutable
data class ScheduleImportDefaults(val form:ScheduleFormSelection,val defaultXnm:String,val defaultXqm:String)

class AcademicRepository(private val context:Context) {
    @Volatile private var uiBenchmark:AcademicUiBenchmark?=null
    internal fun installUiBenchmark() {
        check(BuildConfig.BENCHMARK_FIXTURES)
        uiBenchmark=AcademicUiBenchmark(context)
    }
    val accounts=AccountStore(context)
    private val http=AcademicHttp()
    private val sessionLock=Mutex()
    private val refreshLock=Mutex()
    private val examCourses = MutableStateFlow<List<Course>>(emptyList())
    internal val scheduleExams = examCourses.asStateFlow()
    companion object {
        private val transcriptLock = Mutex()
        private val scheduleDataLock=Any()
        private val settingsDataLock=Any()
    }
    private val prefs by lazy { context.getSharedPreferences("FlutterSharedPreferences",Context.MODE_PRIVATE) }
    fun settings()=runCatching{JSONObject(prefs.getString("flutter.appSettings","{}")?:"{}")}.getOrElse{JSONObject()}
    var scheduleZoom: Float
        get() = prefs.getFloat("native.scheduleZoom", 1f)
        set(value) { prefs.edit().putFloat("native.scheduleZoom", value).apply() }
    /** Merge under one process-wide lock: network refresh and UI saves share this document. */
    private fun updateSettings(message:String="保存设置失败",update:(JSONObject)->Unit):Boolean = synchronized(settingsDataLock) {
        val current=settings()
        val before=current.toString()
        update(current)
        val after=current.toString()
        if(after==before)return@synchronized false
        check(prefs.edit().putString("flutter.appSettings",after).commit()){message}
        true
    }
    suspend fun colors():Map<String,String> = withContext(Dispatchers.IO) {
        val path=settings().optString("courseColorFilePath")
        if(path.isBlank())return@withContext emptyMap()
        val file=File(path).canonicalFile
        require(file.toPath().startsWith(context.filesDir.canonicalFile.toPath())) { "配色文件路径无效" }
        if(!file.isFile)return@withContext emptyMap()
        val objectValue=JSONObject(file.readText())
        objectValue.keys().asSequence().associateWith{objectValue.getString(it)}
    }
    private val scheduleFile = File(context.filesDir, "native-schedule.json")
    private val customFile = File(context.filesDir, "native-custom-courses.json")

    private fun readSnapshot(file: File): String =
        LocalJsonCodec.decode(AtomicFile(file).readFully())

    private fun writeSnapshot(file: File, text: String) =
        writeAtomic(file, LocalJsonCodec.encode(text))

    fun hasSchedule()=scheduleFile.exists() ||
        settings().optString("classScheduleFilePath").takeIf{it.isNotBlank()}?.let{File(it).isFile}==true ||
        synchronized(scheduleDataLock){readCustomCoursesSnapshot().isNotEmpty()}
    private suspend fun <T> authorized(action:suspend (Account)->T):T = withContext(Dispatchers.IO) {
        val account=accounts.read()
        require(account.cookie.isNotBlank() || account.password.isNotBlank()) { "请先登录教务账号" }
        try { action(account) } catch(expired:SessionExpired) {
            val renewed=sessionLock.withLock {
                val latest=accounts.read()
                check(latest.studentID==account.studentID) { "账号已切换，请重试" }
                if(latest.cookie!=account.cookie && latest.cookie.isNotBlank()) latest else {
                    require(latest.studentID.isNotBlank() && latest.password.isNotBlank()) { "登录已过期，请重新登录" }
                    http.login(latest.studentID,latest.password).also(accounts::save)
                }
            }
            action(renewed)
        }
    }
    // Bind pre-upgrade snapshots before switching users, even if the older server omitted XH.
    private fun bindLegacySchedule() {
        val root = scheduleSnapshot() ?: return
        if (root.has("nativeOwner")) return
        writeOwnedSchedule(root)
    }

    private fun writeOwnedSchedule(root: JSONObject) {
        val old = accounts.read()
        val oldId = root.optJSONObject("xsxx")?.optString("XH").orEmpty()
        val owner = when {
            oldId.isNotBlank() -> cacheOwner(Account(studentID = oldId))
            old.studentID.isNotBlank() || old.cookie.isNotBlank() -> cacheOwner(old)
            else -> "local"
        }
        writeSnapshot(scheduleFile, root.put("nativeOwner", owner).toString())
    }

    private fun replaceAccount(account: Account) = synchronized(scheduleDataLock) {
        bindLegacySchedule()
        accounts.save(account)
        examCourses.value = emptyList()
    }
    suspend fun login(id:String,password:String,remember:Boolean)=withContext(Dispatchers.IO) {
        sessionLock.withLock { http.login(id.trim(),password).copy(password=if(remember) password else "").also(::replaceAccount) }
    }
    suspend fun cookieLogin(cookie:String)=withContext(Dispatchers.IO) {
        sessionLock.withLock {
            http.verifyProfile(cookie).also(::replaceAccount)
        }
    }
    suspend fun form(feature:QueryFeature):AcademicForm = uiBenchmark?.choices(feature)?.let{AcademicForm(it)} ?: authorized { account ->
        AcademicProtocol.form(feature.key,http.authenticated(feature.index,account.cookie))
    }
    suspend fun choices(feature:QueryFeature)=form(feature).choices
    private fun fetchRows(path:String,account:Account,data:Map<String,String>,timeout:Int=30_000):List<JSONObject> =
        AcademicProtocol.queryRows(data) { page -> http.authenticated(path,account.cookie,page,timeout) }
    suspend fun query(feature: QueryFeature, parameters: Map<String, String>): List<JSONObject> {
        uiBenchmark?.let { return it.cached(feature).rows }
        if (feature.key == "exams") return refreshLock.withLock {
            authorized { account ->
                val rows = fetchRows(feature.query, account, AcademicRequests.parameters(feature.key, parameters)).validatedExams()
                synchronized(scheduleDataLock) {
                    check(accounts.read().cookie == account.cookie) { "账号已变更，未保存旧账号的考试安排" }
                    saveExams(account, parameters, rows, scheduleTerm())
                }
                rows
            }
        }
        return authorized { account -> queryOtherFeature(feature, parameters, account) }
    }

    private fun queryOtherFeature(feature: QueryFeature, parameters: Map<String, String>, account: Account): List<JSONObject> {
        val data=AcademicRequests.parameters(feature.key,parameters)
        val result=if(feature.key=="classrooms" && parameters["view"]=="day") {
            AcademicRecords.mergeClassrooms(AcademicRecords.daySessions.map{sessions->
                fetchRows(feature.query,account,AcademicRequests.parameters(feature.key,parameters+("sessions" to sessions)))
            })
        }else fetchRows(feature.query,account,data,if(feature.key=="gpa")600_000 else 30_000)
        check(accounts.read().studentID==account.studentID) { "账号已变更，未保存旧账号的查询结果" }
        val cached=JSONObject().put("parameters",JSONObject(parameters)).put("rows",JSONArray(result)).put("savedAt",System.currentTimeMillis())
        writeQueryCache(queryCache(feature, account), cached.toString())
        return result
    }

    private fun writeAtomic(path: File, bytes: ByteArray) {
        val file = AtomicFile(path)
        path.parentFile?.mkdirs()
        val output = file.startWrite()
        try {
            output.write(bytes)
            file.finishWrite(output)
        } catch (error: Throwable) {
            file.failWrite(output)
            throw error
        }
    }

    private fun scheduleSnapshot(): JSONObject? {
        if (!scheduleFile.isFile) return null
        return try {
            JSONObject(readSnapshot(scheduleFile))
        } catch (_: java.io.IOException) {
            // A damaged compressed snapshot must not block a fresh sync or login.
            null
        } catch (_: org.json.JSONException) {
            null
        }
    }

    private fun scheduleTerm() = scheduleSnapshot()?.let(AcademicProtocol::cachedScheduleTerm)

    private fun readExams(account: Account): JSONObject? {
        if (account.cookie.isBlank() && account.password.isBlank()) return null
        return try {
            readQueryCache(queryCache(examFeature, account), allowScheduleFallback = true)
        } catch (_: java.io.IOException) {
            null
        }
    }

    private fun saveExams(
        account: Account, parameters: Map<String, String>, rows: List<JSONObject>, term: Pair<String, String>?,
    ) {
        val cache = JSONObject().put("parameters", JSONObject(parameters)).put("rows", JSONArray(rows))
            .put("savedAt", System.currentTimeMillis())
        val path = queryCache(examFeature, account)
        val matches = cache.forSchedule(term) != null
        if (!matches) {
            // A failed read must not let a filtered search replace the offline timetable.
            val previous = readQueryCache(path, allowScheduleFallback = true)?.forSchedule(term)
            previous?.remove("schedule")
            cache.put("schedule", previous)
        }
        writeQueryCache(path, cache.toString())
        if (matches) examCourses.value = cache.scheduleExamCourses(semester(), term)
    }

    internal suspend fun restoreScheduleExams() = withContext(Dispatchers.IO) {
        synchronized(scheduleDataLock) {
            val cache = readExams(accounts.read())
            examCourses.value = cache?.scheduleExamCourses(semester(), scheduleTerm()).orEmpty()
        }
    }
    suspend fun teachingBuildings(semester:String,campus:String="02"):List<Pair<String,String>> = authorized { account ->
        val parts=semester.split('-');require(parts.size==2){ "请选择学年学期" }
        val body=http.authenticated("cdjy/cdjy_cxXqjc.html?xqh_id=${URLEncoder.encode(campus,"UTF-8")}&xnm=${URLEncoder.encode(parts[0],"UTF-8")}&xqm=${URLEncoder.encode(parts[1],"UTF-8")}&gnmkdm=N2155",account.cookie)
        val rows=JSONObject(body).getJSONArray("lhList")
        listOf("" to "全部")+(0 until rows.length()).map{val row=rows.getJSONObject(it);row.getString("JXLDM") to row.getString("JXLMC")}
    }
    private fun cacheOwner(account: Account): String {
        val identity = account.studentID.ifBlank { account.cookie }
        return java.security.MessageDigest.getInstance("SHA-256").digest(identity.toByteArray())
            .take(12).joinToString("") { "%02x".format(it) }
    }

    private fun queryCache(feature: QueryFeature, account: Account) =
        File(context.filesDir, "native-query-cache/${cacheOwner(account)}/${feature.key}.json")

    // AtomicFile needs external synchronization. Keep compression outside the disk lock.
    private fun writeQueryCache(path: File, text: String) {
        val bytes = LocalJsonCodec.encodeQuery(text)
        synchronized(LocalJsonCodec) { writeAtomic(path, bytes) }
    }

    private fun readQueryBytes(path: File) = synchronized(LocalJsonCodec) {
        AtomicFile(path).openRead().use { LocalJsonCodec.readQuery(it) }
    }

    private fun readQueryCache(path: File, allowScheduleFallback: Boolean = false): JSONObject? {
        // openRead restores a legacy .bak, even when the base file is missing.
        if (!path.isFile && !File(path.path + ".bak").isFile) return null
        return LocalJsonCodec.parse(readQueryBytes(path), allowScheduleFallback)
            ?: throw java.io.IOException("查询缓存已损坏")
    }

    suspend fun cachedQuery(feature:QueryFeature):CachedQuery? = withContext(Dispatchers.IO) {
        uiBenchmark?.let{return@withContext it.cached(feature)}
        val account=accounts.read()
        if(account.cookie.isBlank()&&account.password.isBlank())return@withContext null
        val path = queryCache(feature, account)
        val root = try {
            if (feature.key == "exams") synchronized(scheduleDataLock) { readQueryCache(path) }
            else readQueryCache(path)
        } catch (_: java.io.IOException) {
            null
        } ?: return@withContext null
        val rows=root.getJSONArray("rows");val parameters=root.getJSONObject("parameters")
        CachedQuery(parameters.keys().asSequence().associateWith{parameters.getString(it)},(0 until rows.length()).map{rows.getJSONObject(it)},root.optLong("savedAt"))
    }
    private fun fetchCalendarTerm(account:Account):AcademicCalendarTerm? {
        val calendarHtml=try {
            http.authenticated("xtgl/index_cxAreaFive.html?localeKey=zh_CN&gnmkdm=index",account.cookie)
        } catch (expired:SessionExpired) {
            throw expired
        } catch (cancelled:kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_:Exception) {
            null
        }
        return calendarHtml?.let(AcademicProtocol::parseCalendarTerm)
    }
    suspend fun scheduleImportDefaults():ScheduleImportDefaults = authorized { account ->
        val html=http.authenticated("kbcx/xskbcx_cxXskbcxIndex.html?gnmkdm=N2151",account.cookie)
        val form=AcademicProtocol.parseScheduleForm(html)
        val calendar=fetchCalendarTerm(account)
        val cachedTerm = synchronized(scheduleDataLock) { scheduleTerm() }
        val cachedStartDate=settings().optString("semesterStartDate").take(10).let {
            runCatching { LocalDate.parse(it) }.getOrNull()
        }
        val target=AcademicProtocol.resolveScheduleRefreshTarget(
            form=form,
            calendar=calendar,
            cachedTerm=cachedTerm,
            cachedStartDate=cachedStartDate,
        )
        ScheduleImportDefaults(form=form,defaultXnm=target.xnm,defaultXqm=target.xqm)
    }
    suspend fun refresh():List<Course> = refreshWithResult().courses
    suspend fun refreshWithResult(
        xnmOverride:String? = null,
        xqmOverride:String? = null,
        importExperiment:Boolean? = null,
    ):ScheduleRefreshResult = refreshLock.withLock { authorized { account ->
        val warnings = ScheduleWarnings()
        val owner = cacheOwner(account)
        val cachedTerm = synchronized(scheduleDataLock) {
            scheduleSnapshot()?.takeIf { it.belongsTo(owner, account.studentID) }
                ?.let(AcademicProtocol::cachedScheduleTerm)
        }
        val cachedStart = settings().optString("semesterStartDate").take(10).let {
            runCatching { LocalDate.parse(it) }.getOrNull()
        }
        val calendar = fetchCalendarTerm(account)
        if (calendar == null) warnings.failed("校历", cachedStart != null)
        val target = if (xnmOverride != null && xqmOverride != null) {
            val matched = calendar?.takeIf { it.xnm == xnmOverride && it.xqm == xqmOverride }
            ScheduleRefreshTarget(xnmOverride, xqmOverride, matched?.startDate)
        } else {
            val form = fetchSchedulePart {
                val html = http.authenticated("kbcx/xskbcx_cxXskbcxIndex.html?gnmkdm=N2151", account.cookie)
                AcademicProtocol.parseScheduleForm(html)
            }.getOrElse { failure ->
                if (failure is SessionExpired || cachedTerm == null) throw failure
                warnings.failed("学期选项", true)
                null
            }
            if (form != null) {
                AcademicProtocol.resolveScheduleRefreshTarget(form, calendar, cachedTerm, cachedStart)
            } else {
                val (year, part) = checkNotNull(cachedTerm)
                ScheduleRefreshTarget(year, part, null)
            }
        }
        val term = target.xnm to target.xqm
        val includeExperiments = importExperiment ?: settings().optBoolean("isImportExperimentCourse", true)
        val (theory, experiments, examRows) = coroutineScope {
            val labs = if (includeExperiments) async {
                fetchSchedulePart {
                    parseExperiments(http.authenticated(
                        "xssygl/sykbcx_cxSykbcxxsIndex.html?doType=query&gnmkdm=N2151", account.cookie,
                        AcademicProtocol.experimentScheduleParameters(target.xnm, target.xqm),
                    ))
                }
            } else null
            val exams = async {
                fetchSchedulePart {
                    fetchRows(examFeature.query, account, AcademicRequests.parameters("exams", target.examParameters()))
                        .validatedExams()
                }
            }
            val regular = fetchSchedulePart {
                parseTheory(http.authenticated(
                    "kbcx/xskbcx_cxXsgrkb.html?gnmkdm=N2151", account.cookie,
                    mapOf("xnm" to target.xnm, "xqm" to target.xqm, "kzlx" to "ck", "xsdm" to "", "kclbdm" to ""),
                ))
            }
            Triple(regular, labs?.await(), exams.await().getOrNull())
        }
        val experimentCourses = experiments?.getOrNull()
        var examSyncFailed = examRows == null
        val courses = synchronized(scheduleDataLock) {
            check(accounts.read().cookie == account.cookie) { "账号已变更，未保存旧账号的课表" }
            val previous = if (theory.isFailure || experiments?.isFailure == true) {
                scheduleSnapshot()?.takeIf { it.matchesSchedule(target, owner, account.studentID) }
            } else null
            val merged = mergeSchedule(target, owner, previous, theory.getOrNull(), experimentCourses, includeExperiments, warnings)
            val base = CourseParser.fromServer(merged)
            if (theory.isSuccess || experiments?.isSuccess == true) writeSnapshot(scheduleFile, merged.toString())
            target.semesterStartDate?.let { date ->
                updateSettings("保存学期日期失败") { it.put("semesterStartDate", date.toString()) }
            }
            if (examRows != null) {
                try {
                    saveExams(account, target.examParameters(), examRows, term)
                } catch (_: java.io.IOException) {
                    examSyncFailed = true
                }
            }
            if (examSyncFailed) {
                val cached = readExams(account)?.forSchedule(term)
                warnings.failed("考试安排", cached?.optJSONArray("rows") != null)
                examCourses.value = cached?.scheduleExamCourses(semester(), term).orEmpty()
            }
            applyRoutines(base + readCustomCoursesSnapshot()).also { publish(it) }
        }
        ScheduleRefreshResult(
            courses = courses,
            experimentResult = when {
                !includeExperiments -> ExperimentCourseImportResult.NOT_REQUESTED
                experimentCourses == null -> ExperimentCourseImportResult.FAILED
                experimentCourses.isEmpty() -> ExperimentCourseImportResult.EMPTY
                else -> ExperimentCourseImportResult.IMPORTED
            },
            experimentCourseCount = experimentCourses?.size ?: 0,
            experimentError = experiments?.exceptionOrNull()?.message,
            examSyncFailed = examSyncFailed,
            syncWarning = warnings.message(),
        )
    } }
    suspend fun cached():List<Course> = withContext(Dispatchers.IO) { synchronized(scheduleDataLock){cachedSnapshot()} }
    private fun readBaseScheduleSnapshot():List<Course> {
        return if (scheduleFile.isFile) CourseParser.fromServer(readSnapshot(scheduleFile)) else {
            val path=settings().optString("classScheduleFilePath")
            if(path.isBlank()) emptyList() else {
                val legacy=File(path).canonicalFile
                require(legacy.toPath().startsWith(context.filesDir.canonicalFile.toPath())) { "原课表路径无效" }
                if(legacy.isFile)CourseParser.fromLegacy(legacy.readText())else emptyList()
            }
        }
    }
    private fun readCustomCoursesSnapshot(): List<Course> =
        if (customFile.isFile) CustomCourseCodec.parse(readSnapshot(customFile)) else emptyList()

    private fun writeCustomCoursesSnapshot(courses: List<Course>) =
        writeSnapshot(customFile, CustomCourseCodec.serialize(courses))

    private fun cachedSnapshot():List<Course> = applyRoutines(readBaseScheduleSnapshot()+readCustomCoursesSnapshot())

    suspend fun addCustomCourse(course:Course):List<Course> = withContext(Dispatchers.IO) {
        val cleanTitle=course.title.trim()
        require(cleanTitle.isNotBlank()) { "请输入课程名称" }
        require(course.weekday in 1..7) { "请选择上课星期" }
        require(course.first in 1..11 && course.last in course.first..11) { "请选择有效节次" }
        require(course.weeks.isNotEmpty() && course.weeks.all{it in 1..60}) { "请选择至少一周上课周数" }
        val normalized=course.copy(
            id=if(course.id.startsWith(CustomCourseCodec.ID_PREFIX)) course.id else "${CustomCourseCodec.ID_PREFIX}${java.util.UUID.randomUUID()}",
            title=cleanTitle,
            place=course.place.trim(),
            teacher=course.teacher.trim(),
        )
        synchronized(scheduleDataLock) {
            val candidate = applyRoutines(listOf(normalized)).single()
            requireAvailableCourseTime(candidate, cachedSnapshot() + examCourses.value)
            val nextCustom=readCustomCoursesSnapshot().filterNot{it.id==normalized.id}+normalized
            writeCustomCoursesSnapshot(nextCustom)
            cachedSnapshot().also{publish(it)}
        }
    }

    suspend fun updateCustomCourse(course:Course):List<Course> = addCustomCourse(course)

    suspend fun deleteCustomCourse(courseId:String):List<Course> = withContext(Dispatchers.IO) {
        synchronized(scheduleDataLock) {
            val current=readCustomCoursesSnapshot()
            val nextCustom=current.filterNot{it.id==courseId}
            require(nextCustom.size < current.size) { "课程已删除" }
            writeCustomCoursesSnapshot(nextCustom)
            cachedSnapshot().also{publish(it)}
        }
    }
    private fun routineKey(course:Course)=JSONArray(listOf((course.weekday-1)*5+(course.first-1)/2,course.title,course.teacher,course.place,course.last-course.first+1)).toString()
    private fun applyRoutines(courses:List<Course>):List<Course> {
        val overrides=settings().optJSONObject("courseRoutineOverrides")?:JSONObject()
        return courses.map{it.copy(routine=overrides.optString(routineKey(it),it.routine))}
    }
    suspend fun setRoutine(course:Course,routine:String):List<Course> = withContext(Dispatchers.IO) {
        synchronized(scheduleDataLock) {
        require(routine in setOf("auto","normal","staggered"))
        if (course.isCustom) requireAvailableCourseTime(course.copy(routine = routine), cachedSnapshot() + examCourses.value)
        updateSettings("保存作息失败"){settings->
            val overrides=settings.optJSONObject("courseRoutineOverrides")?:JSONObject()
            if(routine=="auto" && !course.isCustom)overrides.remove(routineKey(course))else overrides.put(routineKey(course),routine)
            settings.put("courseRoutineOverrides",overrides)
        }
        cachedSnapshot().also{publish(it)}
        }
    }
    suspend fun logout()=withContext(Dispatchers.IO){sessionLock.withLock {
        synchronized(scheduleDataLock) {
            bindLegacySchedule()
            accounts.logout()
            examCourses.value = emptyList()
        }
    }}
    suspend fun setSetting(key:String,value:Any)=setSettings(mapOf(key to value))
    suspend fun setSettings(values:Map<String,Any>):Boolean=withContext(Dispatchers.IO) {
        // Validate the whole batch before changing its persisted document.
        values["semesterStartDate"]?.let{value->
            require(LocalDate.parse(value.toString()).dayOfWeek==DayOfWeek.MONDAY) { "学期开始日期应为周一" }
        }
        val changed = updateSettings { current->values.forEach{(key,value)->current.put(key,value)} }
        if (changed && "semesterStartDate" in values) restoreScheduleExams()
        changed
    }
    suspend fun importSchedule(body:String):List<Course> = withContext(Dispatchers.IO) {
        val root = CourseParser.forImport(body)
        synchronized(scheduleDataLock) {
            writeOwnedSchedule(root)
            cachedSnapshot().also{publish(it)}
        }
    }
    suspend fun transcriptTypes():List<Pair<String,String>> = uiBenchmark?.transcriptTypes ?: authorized { account ->
        val html=http.authenticated("bysxxcx/xscjzbdy_dyXscjzbView.html?dyly=dy&time=${System.currentTimeMillis()}&gnmkdm=N558020",account.cookie,
            listOf("jg_id","zyh_id","bh_id","njdm_id").associate{"mapper[$it]" to it})
        Jsoup.parse(html).select("select#gsdygx option").map{it.attr("value") to it.text()}.filter{it.first.isNotBlank()&&it.second.isNotBlank()}.also{require(it.isNotEmpty()){ "未读取到成绩单格式" }}
    }
    internal suspend fun pruneDisposableFiles() = withContext(Dispatchers.IO) {
        transcriptLock.withLock {
            StorageMaintenance.prune(context.cacheDir, context.filesDir)
        }
    }

    internal suspend fun releaseTranscript(session: java.util.UUID) = transcriptLock.withLock {
        AtomicFile(File(context.cacheDir, "sachet-transcript-$session.pdf")).delete()
    }

    suspend fun transcript(type: String, session: java.util.UUID? = null): File {
        uiBenchmark?.let { benchmark ->
            return withContext(Dispatchers.IO) { benchmark.transcript() }
        }
        return transcriptLock.withLock {
            authorized { account -> downloadTranscript(type, account, session) }
        }
    }

    private fun downloadTranscript(type: String, account: Account, session: java.util.UUID?): File {
        require(type.isNotBlank()) { "请选择成绩单格式" }
        val params=listOf("ids","bdykcxzDms","cytjkcxzDms","cytjkclbDms","cytjkcgsDms","bjgbdykcxzDms","bjgbdyxxkcxzDms","djksxmDms","cjbzmcDms","zdyfsxmDms","bdymaxcjbzmcDms","cjdySzxs").associateWith{""}+mapOf("gsdygx" to type,"wjlx" to "pdf")
        val rawLink=http.authenticated("bysxxcx/xscjzbdy_dyList.html?gnmkdm=N558020",account.cookie,params)
        val connection=URL(AcademicProtocol.transcriptUrl(rawLink)).openConnection() as HttpURLConnection
        connection.instanceFollowRedirects=false;connection.connectTimeout=10_000;connection.readTimeout=30_000
        connection.setRequestProperty("Cookie",account.cookie)
        connection.setRequestProperty("Referer",AcademicHttp.BASE)
        try {
            if(connection.responseCode in listOf(302,901))throw SessionExpired()
            check(connection.responseCode==200) { "成绩单下载失败" }
            val file = File(context.cacheDir, if (session == null) "sachet-transcript.pdf" else "sachet-transcript-$session.pdf")
            connection.inputStream.buffered().use { input ->
                val header = input.readNBytes(2048)
                if (!header.decodeToString(0, minOf(header.size, 5)).startsWith("%PDF-")) {
                    if (header.decodeToString().contains("yhm")) throw SessionExpired()
                    error("教务返回的文件不是 PDF")
                }
                val atomic = AtomicFile(file)
                val output = atomic.startWrite()
                try {
                    output.write(header)
                    input.copyTo(output)
                    atomic.finishWrite(output)
                } catch (error: Throwable) {
                    atomic.failWrite(output)
                    throw error
                }
            }
            return file
        } finally{connection.disconnect()}
    }
    suspend fun curriculum(majorId:String):List<JSONObject> = authorized { account ->
        fetchRows("jxzxjhgl/jxzxjhkcxx_cxJxzxjhkcxxIndex.html?doType=query&gnmkdm=N153540",account,
            AcademicRequests.parameters("curriculum",mapOf("jxzxjhxx_id" to majorId)))
    }
    suspend fun schoolMajors(school:String):List<Pair<String,String>> = authorized { account ->
        val body=http.authenticated("xtgl/comm_cxZydmList.html?jg_id=${URLEncoder.encode(school,"UTF-8")}&_=${System.currentTimeMillis()}&gnmkdm=N153540",account.cookie)
        val items=JSONArray(body)
        (0 until items.length()).map{val row=items.getJSONObject(it);row.optString("zyh_id") to row.optString("zymc")}
    }
    suspend fun managedFiles():List<ManagedDataFile> = withContext(Dispatchers.IO) {
        val folders=mapOf("class_schedule" to "schedule","course_color" to "colors","cached_data" to "cache","cached_data_zf" to "cache","native-query-cache" to "cache")
        val files=folders.flatMap{(folder,kind)->
            File(context.filesDir,folder).walkTopDown().maxDepth(4).filter{it.isFile&&it.extension=="json"}.map{ManagedDataFile(it.canonicalPath,it.name,kind,it.length())}.toList()
        }.toMutableList()
        listOf("native-schedule.json" to "schedule","native-colors.json" to "colors").forEach{(name,kind)->
            val file=File(context.filesDir,name);if(file.isFile)files+=ManagedDataFile(file.canonicalPath,name,kind,file.length())
        }
        files.sortedBy{it.name}
    }
    private fun managedFile(value:ManagedDataFile):File {
        val file=File(value.path).canonicalFile
        val allowed=listOf("class_schedule","course_color","cached_data","cached_data_zf","native-query-cache").any{file.toPath().startsWith(File(context.filesDir,it).canonicalFile.toPath())} ||
            file in listOf(scheduleFile.canonicalFile,File(context.filesDir,"native-colors.json").canonicalFile)
        require(allowed){"只能访问课程与查询数据文件"};return file
    }
    private fun File.isQueryCache() = toPath().startsWith(File(context.filesDir, "native-query-cache").canonicalFile.toPath())
    suspend fun readManagedFile(value:ManagedDataFile)=withContext(Dispatchers.IO){
        val path = managedFile(value)
        when {
            path.isQueryCache() -> LocalJsonCodec.decode(readQueryBytes(path))
            path == scheduleFile -> synchronized(scheduleDataLock) {
                readSnapshot(path)
            }
            else -> path.readText()
        }
    }
    suspend fun deleteManagedFile(value: ManagedDataFile) = withContext(Dispatchers.IO) {
        val path = managedFile(value)
        synchronized(if (path.isQueryCache()) LocalJsonCodec else scheduleDataLock) {
            check(path.delete()) { "删除文件失败" }
        }
    }
    suspend fun writeManagedFile(value:ManagedDataFile,body:String)=withContext(Dispatchers.IO){
        val path = managedFile(value)
        if (path.isQueryCache()) {
            LocalJsonCodec.validateEdit(body)
            writeQueryCache(path, body)
            return@withContext
        }
        if (path == scheduleFile) {
            val validated = if (body.trimStart().startsWith("[")) CourseParser.forImport(body).toString()
                else body.also { CourseParser.fromServer(it) }
            synchronized(scheduleDataLock) { writeSnapshot(path, validated) }
            return@withContext
        }
        when(value.kind){
            "schedule" -> if (body.trimStart().startsWith("[")) CourseParser.fromLegacy(body) else CourseParser.fromServer(body)
            "colors"->error("旧课程配色文件仅供查看")
            else->org.json.JSONTokener(body).nextValue().also{require(it is JSONObject||it is JSONArray){"请输入有效的 JSON 数据"}}
        }
        writeAtomic(path, body.toByteArray())
    }
    fun semester():LocalDate=settings().optString("semesterStartDate").take(10).let {
        runCatching{LocalDate.parse(it)}.getOrElse{LocalDate.now().with(java.time.DayOfWeek.MONDAY)}
    }
    // Read the authoritative file under the same lock as writes: a resume callback
    // cannot overwrite a just-refreshed notification timeline with stale UI data.
    suspend fun republish()=withContext(Dispatchers.IO){synchronized(scheduleDataLock){publish(cachedSnapshot())}}
    private fun publish(courses:List<Course>) {
        val settings=settings();val semester=semester()
        val data=JSONObject().put("ready",hasSchedule()).put("semester",semester.toString()).put("themeMode",settings.optInt("themeMode",0))
            .put("themeColor",settings.optString("themeColor","#9F181E"))
            .put("useDynamicColor",settings.optBoolean("useDynamicColor",false))
            .put("liveActivityEnabled",settings.optBoolean("isEnableCourseLiveActivity",true))
        data.put("recurring", CourseTimeline.recurring(courses))
        val published=context.getSharedPreferences("course_widget",Context.MODE_PRIVATE)
        val snapshot=data.toString()
        if(published.getString("data",null)!=snapshot) {
            check(published.edit().putString("data",snapshot).commit()) { "无法保存课程状态" }
        }
        CourseWidgetProvider.refresh(context); CourseLiveActivity.refresh(context)
    }
}
