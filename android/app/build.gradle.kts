plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "cn.zly.threadline"
    compileSdk = 35

    defaultConfig {
        applicationId = "cn.zly.threadline"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0"

        ndk {
            // 首发只发 arm64-v8a（设计「风险」节：四个 ABI 的 .so 会让 APK 太大）。
            abiFilters += listOf("arm64-v8a")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }

    buildFeatures {
        compose = true
        // 演示数据只在 debug 里注入（见 ui/DemoData.kt），release 必须拿到空数据。
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    sourceSets["main"].jniLibs.srcDirs(
        // Rust 产物落在仓库 tmp/（gitignore），不进 android/ 源码树。
        file("../../tmp/data/jniLibs"),
    )
}

dependencies {
    // UniFFI 的 Kotlin 绑定底层走 JNA：必须是 aar 变体，否则缺 libjnidispatch.so 直接 UnsatisfiedLinkError。
    implementation(libs.jna) { artifact { type = "aar" } }

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.material3)

    // 扫码导入（A1.5）：相机预览 + 条码识别。只用 QR 一种码，识别器按格式过滤，
    // 不引入整套 ML Kit（`barcode-scanning` 自带模型，APK 增重但离线可用）。
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.view)
    implementation(libs.mlkit.barcode.scanning)
    // `LocalLifecycleOwner` 已从 compose-ui 搬到 lifecycle-runtime-compose（相机绑生命周期要用）。
    implementation(libs.androidx.lifecycle.runtime.compose)

    // 日志纯件（命名 / 7 天保留 / 尾部读取 / 合并导出）跑 JVM 单测：`gradlew :app:testDebugUnitTest`。
    testImplementation(libs.junit)
}
