import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.tasks.KotlinJvmCompile

// Kotlin 지원은 Android Gradle Plugin 9에 들어 있어 kotlin-android 플러그인을 따로 적용하지 않습니다.
plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

// 1.0 서버의 값. 저장소에 두지 않고 `-Pleap.server=https://…`처럼 빌드할 때 넘긴다. 키가 아니라 공개되는 주소와 번호다.
val leapServer = providers.gradleProperty("leap.server").orNull.orEmpty()
val leapProject = providers.gradleProperty("leap.project").orNull.orEmpty()
val leapProvider = providers.gradleProperty("leap.provider").orNull.orEmpty()
val onlinePolicy = rootProject.file("docs/privacy-policy-1.0.md")
if (leapServer.isNotEmpty()) {
    require(Regex("https://[a-z0-9]([a-z0-9.-]*[a-z0-9])?").matches(leapServer)) { "leap.server는 경로 없는 https 주소여야 합니다." }
    require(leapProject.toLongOrNull()?.let { it > 0 } == true) { "leap.project에 Google Cloud 프로젝트 번호를 넣으세요." }
    // 동의 화면과 답에 그대로 나오고, 서버에는 이 회사만 부르라고 보낸다. 오타가 있으면 없는 회사에 동의를 받고 문의처도 빠진다.
    require(leapProvider in listOf("OpenAI", "Anthropic", "OpenAI, Anthropic", "Anthropic, OpenAI")) { "leap.provider에 서버의 LEAP_MODELS와 LEAP_AGENT_MODELS가 쓰는 회사를 모두 넣으세요. OpenAI와 Anthropic만 쓸 수 있고, 둘이면 ‘OpenAI, Anthropic’처럼 적습니다." }
    // 시험용 키는 암호가 알려져 있다. 그 키로 서명한 앱이 나가면 덮어 설치되는 가짜 앱을 만들어 휴대폰의 기록을 읽을 수 있다.
    require(!System.getenv("LEAP_UPLOAD_KEYSTORE").isNullOrBlank()) { "서버에 연결된 앱은 시험용 키로 서명할 수 없습니다. LEAP_UPLOAD_KEYSTORE에 업로드 키를 넣으세요 (docs/release.md)." }
    require("【" !in onlinePolicy.readText()) { "1.0 처리방침에 빈칸이 남아 있어 서버에 연결된 앱을 만들 수 없습니다: docs/privacy-policy-1.0.md" }
}

android {
    namespace = "io.github.xkg4real.leap"
    compileSdk = libs.versions.androidCompileSdk.get().toInt()

    defaultConfig {
        // Play에 처음 올린 뒤에는 바꿀 수 없습니다. 앱 이름은 LEAP으로 확정했습니다.
        applicationId = "io.github.xkg4real.leap"
        minSdk = libs.versions.androidMinSdk.get().toInt()
        targetSdk = libs.versions.androidTargetSdk.get().toInt()
        versionCode = 28
        versionName = "0.13.0"
    }

    signingConfigs {
        getByName("debug") {
            // 자동 빌드는 저장소 비밀 값 LEAP_DEBUG_KEYSTORE_BASE64에 든 시험용 키로 서명한다 (ci.yml이 파일로 풀어 경로를 넘김).
            // 빌드마다 서명이 같아야 시험 중에 새 APK를 덮어 설치할 수 있고 기기 안 기록이 남는다.
            // 경로가 없으면 (내 컴퓨터에서 빌드할 때) 그 컴퓨터의 기본 디버그 키로 서명한다.
            // 암호는 안드로이드 디버그 키의 관례 값이다. 이 키는 디버그 빌드에만 쓰고, 지켜야 할 것은 키 파일이다.
            System.getenv("LEAP_DEBUG_KEYSTORE")?.takeIf { it.isNotBlank() }?.let { path ->
                storeFile = file(path)
                storeType = "PKCS12"
                storePassword = "android"
                keyAlias = "androiddebugkey"
                keyPassword = "android"
            }
        }
    }

    // 스토어에 올릴 때 쓰는 업로드 키. 파일과 암호는 저장소에 두지 않고 환경 변수로만 받는다 (docs/release.md).
    // 값이 없으면 서명하지 않은 파일이 나온다. CI는 서명하지 않은 채로 만들어 검사만 한다.
    val uploadKey = System.getenv("LEAP_UPLOAD_KEYSTORE")?.takeIf { it.isNotBlank() }?.let { path ->
        fun secret(name: String) = requireNotNull(System.getenv(name)?.takeIf { it.isNotEmpty() }) { "$name 환경 변수가 필요합니다." }
        // 서버 주소를 넣었으면 서명하는 것은 정식 앱이고, 그 방침(privacy-policy-1.0.md)은 위에서 이미 봤다.
        require(leapServer.isNotEmpty() || "【" !in rootProject.file("docs/privacy-policy.md").readText()) { "처리방침에 빈칸이 남아 있어 스토어에 올릴 파일을 서명할 수 없습니다: docs/privacy-policy.md" }
        signingConfigs.create("upload") {
            storeFile = file(path)
            storePassword = secret("LEAP_UPLOAD_STORE_PASSWORD")
            keyAlias = secret("LEAP_UPLOAD_KEY_ALIAS")
            keyPassword = secret("LEAP_UPLOAD_KEY_PASSWORD")
        }
    }

    // 수집 시험 앱의 기록을 보호하기 위해 별도 식별자로 설치한다.
    buildTypes {
        // 스토어에 올리는 앱. 인터넷 권한과 실제 AI에 보내는 코드가 없고, 나머지는 체험판과 같다.
        // 코드를 줄이면 시험한 체험판과 다른 코드가 나가므로 실기기로 확인하기 전에는 켜지 않는다.
        release {
            isMinifyEnabled = false
            // 서버 주소를 넣은 빌드에서는 이 앱의 방침을 보지 않으므로 서명하지 않는다.
            signingConfig = uploadKey.takeIf { leapServer.isEmpty() }
        }
        // 기기 내 예제 전용 시험판. 통신·수집 코드와 분리하고 기존 APK에 ML Kit를 포함하지 않는다.
        create("nano") {
            applicationIdSuffix = ".nano"
            signingConfig = signingConfigs.getByName("debug")
            isDebuggable = false
            matchingFallbacks += "release"
        }
        // 1.0 준비용. 출시 조건을 갖출 때까지 CI가 빌드와 검사만 하고 APK를 배포하지 않는다 (docs/ai-gate.md).
        // 서버 주소를 넣으면 Play에 올릴 정식 앱이다. 업로드 키로 서명하고, 이름은 서버의 LEAP_PACKAGE와 같아야 한다.
        create("online") {
            if (leapServer.isEmpty()) applicationIdSuffix = ".online"
            signingConfig = if (leapServer.isEmpty()) signingConfigs.getByName("debug") else uploadKey
            isDebuggable = false
            matchingFallbacks += "release"
            buildConfigField("String", "LEAP_SERVER", "\"$leapServer\"")
            buildConfigField("String", "LEAP_PROVIDER", "\"$leapProvider\"")
            buildConfigField("long", "LEAP_CLOUD_PROJECT", "${leapProject.ifEmpty { "0" }}L")
        }
        // 시험자가 쓰는 앱. 본인 API 키로 AI 회사에 바로 보내는 코드와 인터넷 권한은 여기에만 있다 (src/preview).
        create("preview") {
            applicationIdSuffix = ".preview"
            signingConfig = signingConfigs.getByName("debug")
            isDebuggable = false
            matchingFallbacks += "release"
        }
    }

    // 비서의 동의, 매일 살펴보기, 보낸 내역. 밖으로 보내는 두 앱만 함께 쓰고 스토어용과 디버그 앱에는 들어가지 않는다.
    for (type in listOf("preview", "online")) sourceSets.getByName(type) { kotlin.srcDir("src/outside/kotlin") }

    // 사진 OCR과 한국어 모델은 체험판에만 포함한다.
    for (type in listOf("debug", "release", "online", "nano")) sourceSets.getByName(type) { kotlin.srcDir("src/noOcr/kotlin") }
    for (type in listOf("debug", "release", "online", "preview")) sourceSets.getByName(type) { kotlin.srcDir("src/noNano/kotlin") }

    testOptions {
        unitTests.isIncludeAndroidResources = true
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

// 원문은 앱 밖에 하나만 두고 빌드할 때 복사해 넣는다. 처리방침은 docs, 실제 AI에 보내는 요청 형식과 시험 문제는 ml에 있다.
abstract class CopyAsset : DefaultTask() {
    @get:InputFile @get:PathSensitive(PathSensitivity.NONE) abstract val source: RegularFileProperty
    @get:Input abstract val fileName: Property<String>
    @get:OutputDirectory abstract val assets: DirectoryProperty

    @TaskAction fun copy() {
        source.get().asFile.copyTo(assets.file(fileName).get().asFile, overwrite = true)
    }
}

androidComponents {
    onVariants { variant ->
        fun add(name: String, from: String, to: String) {
            val copy = tasks.register<CopyAsset>("copy${variant.name.replaceFirstChar(Char::uppercase)}$name") {
                source.set(rootProject.layout.projectDirectory.file(from))
                fileName.set(to)
            }
            variant.sources.assets?.addGeneratedSourceDirectory(copy, CopyAsset::assets)
        }
        add("Policy", if (variant.name == "online") "docs/privacy-policy-1.0.md" else "docs/privacy-policy.md", "privacy-policy.md")
        if (variant.name == "preview") add("Requests", "ml/requests.json", "requests.json")
    }
}

// 디버그가 아닌 세 시험판의 전용 기능도 단위 시험한다.
androidComponents {
    for (type in listOf("preview", "online", "nano")) beforeVariants(selector().withBuildType(type)) { variant ->
        variant.hostTests[com.android.build.api.variant.HostTestBuilder.UNIT_TEST_TYPE]?.enable = true
    }
}

// 회사 키 서버와 함께 견주는 파일은 앱에 들어가지 않는다. 적어 두지 않으면 이 파일만 바뀌었을 때 시험을 건너뛰고 통과로 적는다.
tasks.withType<Test>().configureEach {
    val shared = if ("Preview" in name) listOf("ml/agent.json", "ml/talk.json") else if ("Online" in name) listOf("ml/steps.json") else emptyList()
    if (shared.isNotEmpty()) inputs.files(rootProject.files(shared)).withPropertyName("agentFiles").withPathSensitivity(PathSensitivity.NAME_ONLY)
}

tasks.withType<KotlinJvmCompile>().configureEach {
    compilerOptions.jvmTarget.set(JvmTarget.JVM_17)
}

// 원본 tess-two의 x86_64 라이브러리만 4KB 전용이다. 같은 태그의 소스를 16KB 정렬로
// 다시 빌드한 파일로 조립한다. 다른 ABI와 Java API는 원본 그대로 유지한다 (ocr/README.md).
val tessTwoOriginal = configurations.create("tessTwoOriginal") {
    isCanBeConsumed = false
    isTransitive = false
}
val previewOcr by tasks.registering(Zip::class) {
    archiveFileName.set("tess-two-9.1.0-16k.aar")
    destinationDirectory.set(layout.buildDirectory.dir("ocr"))
    from(tessTwoOriginal.elements.map { zipTree(it.single().asFile) }) {
        exclude("jni/x86_64/**")
    }
    from(zipTree("ocr/x86_64.zip"))
}

dependencies {
    implementation(project(":shared"))
    implementation(project(":assistantUi"))
    "nanoImplementation"(libs.mlkit.genai.prompt)
    // 밖으로 나가는 코드는 online 빌드에만 들어간다. CI가 다른 APK에 없는지 확인한다.
    "onlineImplementation"(project(":aiGate"))
    "onlineImplementation"(libs.play.integrity)
    // 해지할 때 쓰는 앱 안의 브라우저. 체험판에만 들어간다.
    "previewImplementation"(libs.androidx.webkit)
    add(tessTwoOriginal.name, "com.rmtheis:tess-two:9.1.0@aar")
    "previewImplementation"(files(previewOcr.flatMap { it.archiveFile }))

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.activity.compose)

    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.junit)
    testImplementation(libs.androidx.compose.test)
}
