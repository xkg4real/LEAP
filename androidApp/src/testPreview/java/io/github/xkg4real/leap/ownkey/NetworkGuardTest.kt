package io.github.xkg4real.leap.ownkey

import android.Manifest
import android.app.Application
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import androidx.test.core.app.ApplicationProvider
import io.github.xkg4real.leap.R
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/** 밖으로 나가는 코드는 Https.kt 하나이고, 연결할 수 있는 곳은 두 회사뿐이다. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class NetworkGuardTest {
    /** 체험판 APK에 들어가는 이 저장소의 소스 전부. */
    private val sources = listOf("src/main", "src/preview", "../assistantUi/src/main", "../shared/src/commonMain", "../shared/src/exam").map(::File)
        .flatMap { root -> check(root.isDirectory); root.walkTopDown().filter { it.extension in setOf("kt", "java") } }

    // java.net은 주소를 해석하는 클래스까지 통째로 막는다. 지금 쓰는 곳이 없어 예외를 둘 이유가 없다.
    private val network = Regex("java\\.net\\.|javax\\.net|HttpURLConnection|HttpsURLConnection|\\b(Server|Datagram|SSL)?Socket(Channel|Factory)?\\b|" +
        "openConnection|openStream\\(|android\\.webkit|\\bWebView\\b|okhttp|retrofit|io\\.ktor|android\\.net\\.http|cronet|DownloadManager|MediaPlayer|ConnectivityManager")

    @Test fun onlyOneFileReachesTheInternet() {
        assertTrue(sources.size > 100)
        assertEquals(listOf("Https.kt"), sources.filter { network.containsMatchIn(it.readText()) }.map { it.name })
        for (line in listOf("URL(x).openConnection()", "import java.net.URL", "val s = Socket(host, 443)", "WebView(context)", "okhttp3.OkHttpClient()", "SSLSocketFactory.getDefault()"))
            assertTrue(line, network.containsMatchIn(line))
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

    @Test fun onlyTheTwoCompaniesOfTheRequestsAreReachable() {
        val root = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File("src/preview/res/xml/network_security.xml")).documentElement
        fun Element.all(name: String) = getElementsByTagName(name).let { list -> List(list.length) { list.item(it) as Element } }
        val base = root.all("base-config").single()
        assertEquals("false", base.getAttribute("cleartextTrafficPermitted"))
        assertEquals(1, base.all("trust-anchors").size)
        assertEquals(0, base.all("certificates").size)
        assertEquals(0, root.all("debug-overrides").size)
        val domains = root.all("domain-config").single()
        assertEquals("false", domains.getAttribute("cleartextTrafficPermitted"))
        assertEquals(listOf("system"), domains.all("certificates").map { it.getAttribute("src") })
        assertTrue(domains.all("domain").all { it.getAttribute("includeSubdomains") == "false" })
        assertEquals(spec.models.map { it.url.removePrefix("https://").substringBefore('/') }.toSet(), domains.all("domain").map { it.textContent.trim() }.toSet())
    }

    /** 믿는 인증서를 비워 둔 칸을 Android가 "기본값을 쓰라"로 읽으면 모든 곳이 열린다. 가장 낮은 지원 버전과 최신 버전의 해석기로 직접 확인한다. */
    @Config(sdk = [26, 35]) @Test fun androidReadsTheEmptyListAsTrustingNobody() {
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
        assertEquals(0, anchors(rest).size)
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
        assertEquals(listOf("io.github.xkg4real.leap.automation.PaymentListener"), info.services.orEmpty().map { it.name }.filter { "leap" in it })
    }

    @Test fun thePolicyNamesEveryReceiverAndHowLongTheKeyStays() {
        val trial = File("../docs/privacy-policy.md").readText().substringAfter("## 15.")
        for (model in spec.models) assertTrue(model.company, "${model.company}(미국)" in trial)
        assertTrue("앱을 떠난 지 ${OwnKeyConnection.KEEP_MILLIS / 60_000}분이 지나면 잊습니다" in trial)
    }
}
