package io.github.xkg4real.leap.ownkey

import android.Manifest
import android.app.Application
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import androidx.test.core.app.ApplicationProvider
import io.github.xkg4real.leap.R
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.w3c.dom.Element
import java.io.File
import java.io.IOException
import javax.xml.parsers.DocumentBuilderFactory

/** 앱이 스스로 보내는 코드는 Https.kt 하나이고 보내는 곳은 두 회사뿐이다. 웹페이지를 여는 코드는 해지 전용 브라우저의 WebViewDriver.kt 하나뿐이다. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class NetworkGuardTest {
    /** 체험판 APK에 들어가는 이 저장소의 소스 전부. */
    private val sources = listOf("src/main", "src/outside", "src/preview", "../assistantUi/src/main", "../shared/src/commonMain", "../shared/src/exam").map(::File)
        .flatMap { root -> check(root.isDirectory); root.walkTopDown().filter { it.extension in setOf("kt", "java") } }

    // java.net은 주소를 해석하는 클래스까지 통째로 막는다. 지금 쓰는 곳이 없어 예외를 둘 이유가 없다.
    private val network = Regex("java\\.net\\.|javax\\.net|HttpURLConnection|HttpsURLConnection|\\b(Server|Datagram|SSL)?Socket(Channel|Factory)?\\b|" +
        "openConnection|openStream\\(|okhttp|retrofit|io\\.ktor|android\\.net\\.http(?!\\.SslError)|cronet|DownloadManager|MediaPlayer|ConnectivityManager")
    // SslError는 웹 화면이 알려 주는 인증서 오류다. 보내는 데 쓰는 것이 아니다.
    private val pages = Regex("android\\.webkit|androidx\\.webkit|\\bWebView\\b|GeckoView|android\\.net\\.http\\.SslError")

    @Test fun onlyOneFileSendsAndOnlyOneFileOpensWebPages() {
        fun using(code: Regex, files: List<File> = sources) = files.filter { code.containsMatchIn(it.readText()) }.map { it.path }
        assertTrue(sources.size > 100)
        val preview = "src/preview/kotlin/io/github/xkg4real/leap"
        assertEquals(listOf("$preview/ownkey/Https.kt"), using(network))
        assertEquals(listOf("$preview/browser/WebViewDriver.kt"), using(pages))
        for (line in listOf("URL(x).openConnection()", "import java.net.URL", "val s = Socket(host, 443)", "okhttp3.OkHttpClient()", "SSLSocketFactory.getDefault()", "import android.net.http.HttpEngine")) assertTrue(line, network.containsMatchIn(line))
        for (line in listOf("WebView(context)", "import android.webkit.CookieManager", "androidx.webkit.WebViewCompat")) assertTrue(line, pages.containsMatchIn(line))
        // 스토어용과 디버그 앱, 1.0 준비용 앱에는 브라우저가 없다.
        val others = listOf("src/main", "src/outside", "src/debug", "src/online", "../assistantUi/src/main", "../aiGate/src/main", "../shared/src/commonMain").map(::File)
            .flatMap { root -> check(root.isDirectory); root.walkTopDown().filter { it.extension in setOf("kt", "java", "xml") } }
        assertEquals(emptyList<String>(), using(pages, others))
        val build = File("build.gradle.kts").readText()
        assertEquals("\"previewImplementation\"(libs.androidx.webkit)", build.lines().single { "webkit" in it }.trim())
        // 인터넷 권한이 없는 앱에는 비서의 동의와 보낸 내역을 다루는 코드도 넣지 않는다.
        assertEquals("""for (type in listOf("preview", "online")) sourceSets.getByName(type) { kotlin.srcDir("src/outside/kotlin") }""", build.lines().single { "src/outside" in it }.trim())
    }

    /** 시스템 설정이 브라우저 때문에 넓어진 만큼, 앱이 스스로 보내는 길은 코드가 두 회사로 묶는다. */
    @Test fun theSendingFileRefusesEveryOtherAddress() = runBlocking {
        assertEquals(spec.models.map { it.url.removePrefix("https://").substringBefore('/') }.toSet(), HOSTS)
        var opened = 0
        val https = Https { opened++; throw IOException() }
        for (url in listOf("https://example.com/v1", "https://api.openai.com.example.com/", "http://api.openai.com/", "https://api.anthropic.com:8443/", "https://api.openai.com@example.com/"))
            assertTrue(url, runCatching { https.post(url, emptyMap(), ByteArray(0), 1_000) }.exceptionOrNull() is IllegalArgumentException)
        assertEquals(0, opened)
        assertTrue(runCatching { https.post(spec.models[0].url, emptyMap(), ByteArray(0), 1_000) }.exceptionOrNull() is HttpsException)
        assertEquals(1, opened)
    }

    /** 보내는 부분을 부르는 곳도 정해져 있다. 새 화면이 몰래 보내면 여기서 걸린다. */
    @Test fun onlyTheTwoClientsUseThatFileAndOnlyTheRouterTheExamAndTheSecretarySend() {
        fun users(name: String) = sources.filter { Regex(name).containsMatchIn(it.readText()) }.map { it.name }.toSet()
        assertEquals(setOf("Https.kt", "VendorClient.kt", "AgentClient.kt"), users("\\bHttps\\("))
        assertEquals(setOf("VendorClient.kt", "OwnKeyConnection.kt", "OwnKeyApplication.kt"), users("\\bVendorClient\\b"))
        assertEquals(setOf("OwnKeyConnection.kt", "Exam.kt"), users("connection\\.(ask|record)\\(|client\\(\\)\\."))
        // 비서의 요청은 키와 동의를 지키는 길 하나로만 나간다.
        assertEquals(setOf("OwnKeyConnection.kt"), users("\\bpost\\(\\)\\."))
        assertEquals(setOf("AgentClient.kt"), users("\\bline\\.send\\("))
    }

    /** 해지 전용 브라우저가 여러 사이트를 열어야 하므로 기본값은 시스템 인증서를 믿는다. 사용자가 넣은 인증서와 http는 어디에서도 믿지 않는다. */
    @Test fun onlyTheSystemsCertificatesAreTrustedAndTheTwoCompaniesAreNamed() {
        val root = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File("src/preview/res/xml/network_security.xml")).documentElement
        fun Element.all(name: String) = getElementsByTagName(name).let { list -> List(list.length) { list.item(it) as Element } }
        val base = root.all("base-config").single()
        assertEquals("false", base.getAttribute("cleartextTrafficPermitted"))
        assertEquals(1, base.all("trust-anchors").size)
        assertEquals(listOf("system"), base.all("certificates").map { it.getAttribute("src") })
        assertEquals(0, root.all("debug-overrides").size)
        val domains = root.all("domain-config").single()
        assertEquals("false", domains.getAttribute("cleartextTrafficPermitted"))
        assertEquals(listOf("system"), domains.all("certificates").map { it.getAttribute("src") })
        assertTrue(domains.all("domain").all { it.getAttribute("includeSubdomains") == "false" })
        assertEquals(spec.models.map { it.url.removePrefix("https://").substringBefore('/') }.toSet(), domains.all("domain").map { it.textContent.trim() }.toSet())
    }

    /** 가장 낮은 지원 버전과 최신 버전의 해석기로 직접 확인한다. */
    @Config(sdk = [26, 35]) @Test fun androidReadsTheSettingsAsWritten() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val parser = Class.forName("android.security.net.config.XmlConfigSource")
        val number = Int::class.javaPrimitiveType
        // Android 8에서는 디버그 여부, 대상 버전, 샌드박스 버전을 따로 받는다.
        val source = if (Build.VERSION.SDK_INT < 28) parser.getConstructor(Context::class.java, number, Boolean::class.javaPrimitiveType, number, number)
            .newInstance(context, R.xml.network_security, false, context.applicationInfo.targetSdkVersion, 1)
        else parser.getConstructor(Context::class.java, number, ApplicationInfo::class.java).newInstance(context, R.xml.network_security, context.applicationInfo)
        fun Any.call(name: String): Any? = javaClass.methods.first { it.name == name && it.parameterCount == 0 }.apply { isAccessible = true }.invoke(this)
        fun anchors(config: Any) = config.javaClass.getDeclaredField("mCertificatesEntryRefs").apply { isAccessible = true }.get(config) as List<*>
        val rest = source.call("getDefaultConfig")!!
        assertEquals(1, anchors(rest).size)
        assertEquals(false, rest.call("isCleartextTrafficPermitted"))
        val pairs = source.call("getPerDomainConfigs") as Set<*>
        assertEquals(2, pairs.size)
        for (pair in pairs) {
            val config = pair!!.javaClass.getField("second").get(pair)!!
            assertEquals(1, anchors(config).size)
            assertEquals(false, config.call("isCleartextTrafficPermitted"))
        }
    }

    @Test fun theTrialAppKeepsTheListenerAndAddsOnlyTheInternet() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val info = context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS or PackageManager.GET_SERVICES)
        val asked = info.requestedPermissions.orEmpty().toList()
        assertTrue(Manifest.permission.INTERNET in asked)
        assertFalse(Manifest.permission.ACCESS_NETWORK_STATE in asked || asked.any { "SMS" in it })
        val meta = context.packageManager.getApplicationInfo(context.packageName, PackageManager.GET_META_DATA).metaData
        for (name in listOf("MetricsOptOut", "EnableSafeBrowsing")) assertTrue(name, meta.getBoolean("android.webkit.WebView.$name"))
        // 해지 도우미는 접근성 설정에 나타나게 늘 켜 두지만, 시스템만 연결할 수 있고 동의하기 전에는 스스로 꺼진다(PilotTest).
        val services = info.services.orEmpty().filter { "leap" in it.name }.associate { it.name.removePrefix("io.github.xkg4real.leap.") to it.permission }
        assertEquals(mapOf("automation.PaymentListener" to Manifest.permission.BIND_NOTIFICATION_LISTENER_SERVICE, "pilot.PilotService" to Manifest.permission.BIND_ACCESSIBILITY_SERVICE), services)
    }

    @Test fun thePolicyNamesEveryReceiverAndHowLongTheKeyStays() {
        val trial = File("../docs/privacy-policy.md").readText().substringAfter("## 15.")
        for (model in spec.models) assertTrue(model.company, "${model.company}(미국)" in trial)
        assertTrue("앱을 떠난 지 ${OwnKeyConnection.KEEP_MILLIS / 60_000}분이 지나면 잊습니다" in trial)
    }
}
