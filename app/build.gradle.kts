plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

// Máy chủ NoteCraft công khai mặc định (gradle.properties: notecraft.serverUrl). Trống = máy chủ LAN qua hotspot.
val serverUrl = providers.gradleProperty("notecraft.serverUrl").getOrElse("").trim()
require(serverUrl.isEmpty() || Regex("""^https://[A-Za-z0-9.-]+(:\d+)?/?$""").matches(serverUrl)) {
    "notecraft.serverUrl phải có dạng https://ten-mien (không đường dẫn), đang là: $serverUrl"
}

android {
    namespace = "com.example.notecraft"
    compileSdk {
        version = release(36) {
            minorApiLevel = 1
        }
    }

    defaultConfig {
        applicationId = "com.example.notecraft"
        minSdk = 26
        targetSdk = 36
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        versionCode = 1
        versionName = "1.0.0"

        buildConfigField("String", "SERVER_URL", "\"$serverUrl\"")

        ndk { abiFilters += listOf("armeabi-v7a", "arm64-v8a", "x86_64") }
    }

    androidResources { noCompress.add("tflite") }

    buildTypes {
        release {
            optimization {
                enable = false
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        compose = true
        buildConfig = true   // BuildConfig.DEBUG: ẩn công cụ kiểm thử mô hình ở bản phát hành
    }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons)
    implementation(libs.compose.material.icons.extended)
    debugImplementation(libs.compose.ui.tooling)

    // Lưu ghi chú offline
    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)

    // Nhắc ôn tập, đồng bộ nền
    implementation(libs.work.runtime)

    // Đăng nhập Google (Credential Manager). Máy chủ NoteCraft tự kiểm tra token, không dùng Firebase.
    implementation(libs.credentials)
    implementation(libs.credentials.play.services)
    implementation(libs.googleid)

    // Hiển thị Markdown + công thức LaTeX
    implementation(libs.markwon.core)
    implementation(libs.markwon.latex)
    implementation(libs.markwon.inline.parser)
    implementation(libs.markwon.strikethrough)
    implementation(libs.markwon.tables)
    implementation(libs.markwon.tasklist)

    // Gọi máy chủ Node.js (REST API)
    implementation(libs.retrofit)
    implementation(libs.retrofit.gson)
    implementation(libs.okhttp)
    implementation(libs.okhttp.logging)

    // Nhận dạng công thức trên máy: LiteRT chạy mô hình, OpenCV tiền xử lý ảnh, CameraX chụp ảnh
    implementation(libs.litert)
    implementation(libs.opencv)
    implementation(libs.camera.core)
    implementation(libs.camera.camera2)
    implementation(libs.camera.lifecycle)
    implementation(libs.camera.view)
    implementation("com.google.zxing:core:3.5.3")

    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    androidTestImplementation("androidx.test:runner:1.7.0")
    testImplementation(libs.junit)
    testImplementation(libs.coroutines.test)
}
