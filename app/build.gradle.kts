import java.io.File
import java.util.Base64

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// الأيقونة وصورة التصميم ملفان ثنائيان لا يمران عبر موصل GitHub
// النصي، لذا يُحفظان Base64 نصيًا ويُفكّان هنا وقت تهيئة البناء
// إلى res/drawable-nodpi حتى يراهما تحليل الموارد ويبنيا في APK.
fun decodeAsset(sourceName: String, targetName: String, resDir: String = "drawable-nodpi") {
    val source = File(projectDir, sourceName)
    if (!source.exists()) return
    val target = File(projectDir, "src/main/res/$resDir/$targetName")
    target.parentFile.mkdirs()
    val cleaned = source.readText().replace(Regex("\\s"), "")
    target.writeBytes(Base64.getDecoder().decode(cleaned))
}
decodeAsset("icon.png.b64", "ic_launcher.png")
decodeAsset("design.jpg.b64", "design.jpg")
decodeAsset("order_alert.wav.b64", "order_alert.wav", "raw")

android {
    namespace = "com.waqas.waterstore"
    compileSdk = 34
    defaultConfig {
        applicationId = "com.waqas.waterstore"
        minSdk = 24
        targetSdk = 34
        versionCode = 13
        versionName = "1.2.0"
    }
    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    // لا مكتبات خارجية وقت التشغيل: Android SDK وKotlin فقط،
    // والخادم عبر واجهات Firebase REST الرسمية.
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
