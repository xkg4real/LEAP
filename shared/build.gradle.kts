import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.tasks.KotlinJvmCompile

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kotlin.multiplatform.library)
}

kotlin {
    // 안드로이드 SDK나 맥 없이도 공용 코어 시험을 돌리기 위한 타깃입니다.
    jvm()

    android {
        namespace = "io.github.xkg4real.leap.shared"
        compileSdk = libs.versions.androidCompileSdk.get().toInt()
        minSdk = libs.versions.androidMinSdk.get().toInt()
    }

    // 아이폰용 빌드는 Xcode가 깔린 맥에서만 만들어집니다.
    listOf(iosArm64(), iosSimulatorArm64()).forEach { target ->
        target.binaries.framework {
            baseName = "Shared"
            isStatic = true
        }
    }

    sourceSets {
        commonTest.dependencies {
            implementation(kotlin("test"))
        }
        // 말로 기록하기의 채점기. 체험판의 채점 화면도 같은 파일을 쓴다.
        jvmTest { kotlin.srcDir("src/exam/kotlin") }
    }
}

tasks.withType<KotlinJvmCompile>().configureEach {
    compilerOptions.jvmTarget.set(JvmTarget.JVM_17)
}

// 회사 키 서버가 읽는 파일이 앱의 코드와 같은지 견준다. `-Pleap.export`를 붙이면 다시 만든다 (ml/README.md).
tasks.named<Test>("jvmTest") {
    inputs.files(rootProject.fileTree("ml") { include("agent*.json", "leaks.json") }).withPropertyName("agentFiles").withPathSensitivity(PathSensitivity.NAME_ONLY)
    systemProperty("leap.export", providers.gradleProperty("leap.export").isPresent)
}
