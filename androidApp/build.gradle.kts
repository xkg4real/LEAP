import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.tasks.KotlinJvmCompile

// Kotlin 지원은 Android Gradle Plugin 9에 들어 있어 kotlin-android 플러그인을 따로 적용하지 않습니다.
plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "io.github.xkg4real.leap"
    compileSdk = libs.versions.androidCompileSdk.get().toInt()

    defaultConfig {
        // 가칭입니다. Play에 처음 올린 뒤에는 바꿀 수 없으니 그 전에 확정합니다.
        applicationId = "io.github.xkg4real.leap"
        minSdk = libs.versions.androidMinSdk.get().toInt()
        targetSdk = libs.versions.androidTargetSdk.get().toInt()
        versionCode = 17
        versionName = "0.9.4"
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

    // 수집 시험 앱의 기록을 보호하기 위해 별도 식별자로 설치한다.
    buildTypes {
        // Only this separately installed variant contains the Mistral HTTPS and USB demo transports.
        create("lab") {
            applicationIdSuffix = ".lab"
            signingConfig = signingConfigs.getByName("debug")
            isDebuggable = false
            matchingFallbacks += "release"
        }
        create("preview") {
            applicationIdSuffix = ".preview"
            signingConfig = signingConfigs.getByName("debug")
            isDebuggable = false
            matchingFallbacks += "release"
        }
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
    }

    buildFeatures {
        compose = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

// 처리방침은 docs의 원문 하나만 관리한다. 앱에는 빌드할 때 복사해 넣는다.
abstract class CopyPolicy : DefaultTask() {
    @get:InputFile @get:PathSensitive(PathSensitivity.NONE) abstract val policy: RegularFileProperty
    @get:OutputDirectory abstract val assets: DirectoryProperty

    @TaskAction fun copy() {
        policy.get().asFile.copyTo(assets.file("privacy-policy.md").get().asFile, overwrite = true)
    }
}

androidComponents {
    onVariants { variant ->
        val copy = tasks.register<CopyPolicy>("copy${variant.name.replaceFirstChar(Char::uppercase)}Policy") {
            policy.set(rootProject.layout.projectDirectory.file("docs/privacy-policy.md"))
        }
        variant.sources.assets?.addGeneratedSourceDirectory(copy, CopyPolicy::assets)
    }
}

// Lab is signed for installation without enabling debugging on the device.
androidComponents {
    beforeVariants(selector().withBuildType("lab")) { variant ->
        variant.hostTests[com.android.build.api.variant.HostTestBuilder.UNIT_TEST_TYPE]?.enable = true
    }
}

tasks.withType<KotlinJvmCompile>().configureEach {
    compilerOptions.jvmTarget.set(JvmTarget.JVM_17)
}

dependencies {
    implementation(project(":shared"))
    implementation(project(":assistantUi"))

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.activity.compose)

    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.junit)
    testImplementation(libs.androidx.compose.test)
}
