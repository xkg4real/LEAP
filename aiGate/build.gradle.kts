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

dependencies {
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
}
