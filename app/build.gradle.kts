plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

// 版本號：GitHub Actions 會用 KM_VERSION_CODE 帶入 run_number，本機建置預設 1
val kmVersionCode = (System.getenv("KM_VERSION_CODE") ?: "1").toInt()

// 正式簽章金鑰只放在 GitHub Secrets（或本機的 release.keystore），絕不進版控。
// 這支 App 存有個資，金鑰外流等於別人可以做出「能覆蓋安裝的假更新」。
val releaseKey = file("release.keystore")
val releasePass: String? = System.getenv("KM_KEY_PASSWORD") ?: file("release.password").takeIf { it.exists() }?.readText()?.trim()

android {
    namespace = "com.kamaje122.kmpeople"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.kamaje122.kmpeople"
        minSdk = 29
        targetSdk = 35
        versionCode = kmVersionCode
        versionName = "1.0.$kmVersionCode"
        // 程式內更新（In-app Update）要查詢的 GitHub repo
        buildConfigField("String", "UPDATE_REPO", "\"${System.getenv("GITHUB_REPOSITORY") ?: "kamaJe122/KM-People"}\"")
    }

    signingConfigs {
        if (releaseKey.exists() && releasePass != null) create("km") {
            storeFile = releaseKey
            storePassword = releasePass
            keyAlias = "km"
            keyPassword = releasePass
        }
    }

    buildTypes {
        debug {
            // 只有測試版可以指到假的 Notion 伺服器；正式版永遠是 api.notion.com
            buildConfigField("String", "NOTION_BASE", "\"${System.getenv("KM_NOTION_BASE") ?: "https://api.notion.com"}\"")
        }
        release {
            isMinifyEnabled = false
            buildConfigField("String", "NOTION_BASE", "\"https://api.notion.com\"")
            signingConfig = signingConfigs.findByName("km")
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    testOptions {
        unitTests.isIncludeAndroidResources = true
        // 電腦版 Java 的連線不認得 PATCH，測試時要能換掉（見 FakeWorkspace）
        unitTests.all { it.maxParallelForks = 2; it.jvmArgs("--add-opens=java.base/java.net=ALL-UNNAMED") }
    }
    lint { checkReleaseBuilds = false }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons)
    debugImplementation(libs.androidx.compose.ui.tooling)

    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)

    // 登入 Google 雲端（自動備份）
    implementation(libs.play.services.auth)

    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
}
