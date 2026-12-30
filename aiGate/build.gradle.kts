import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.tasks.KotlinJvmCompile

// 네트워크로 나가는 유일한 코드. 다른 모듈에 의존하지 않으므로 원장이나 알림의 자료형을 받을 수 없다.
// androidApp의 online 빌드만 이 모듈을 포함하고, 지금 배포하는 앱에는 들어가지 않는다.
plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "io.github.xkg4real.leap.gate"
    compileSdk = libs.versions.androidCompileSdk.get().toInt()
    defaultConfig { minSdk = libs.versions.androidMinSdk.get().toInt() }
    testOptions { unitTests.isIncludeAndroidResources = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

tasks.withType<KotlinJvmCompile>().configureEach {
    compilerOptions.jvmTarget.set(JvmTarget.JVM_17)
}

// 서버와 함께 견주는 파일과 시험이 띄우는 서버. 적어 두지 않으면 서버만 바뀌었을 때 시험을 건너뛰고 통과로 적는다.
tasks.withType<Test>().configureEach {
    inputs.files(rootProject.fileTree("backend") { include("*.py") }, rootProject.fileTree("ml") { include("steps.json", "agent*.json", "*.py") })
        .withPropertyName("serverFiles").withPathSensitivity(PathSensitivity.RELATIVE)
}

dependencies {
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
}
