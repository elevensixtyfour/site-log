import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "app.sitelog"
    compileSdk = 35

    defaultConfig {
        applicationId = "app.sitelog"
        minSdk = 26
        targetSdk = 35
        // Bump BOTH on every new build: versionCode +1, versionName up a step.
        // History: 0.1 first version (sites by WL/20XX/XXXXX reference, in-app camera with location + time,
        //              gallery import, captions, PDF report, save to OneDrive / share, in-app updates)
        //          0.2 shutter on a right-hand rail; "Upload to OneDrive" hands the PDF to the OneDrive app's Upload
        //              screen (OneDrive doesn't appear in Android's save screen), asks afterwards whether it uploaded
        //          0.3 camera rebuilt: controls in the black margins beside the picture (no band over it in landscape),
        //              lens buttons (ultra-wide/telephoto where the phone offers them), exposure −/+, grid, focus ring
        //          0.4 visit history + calendar (logged from photo days, add by hand, share a month), West Lindsey planning
        //              portal: application page in-app, address/proposal looked up when adding a site, proposal on the PDF
        //          0.5 location map on the last PDF page: OpenStreetMap tiles, numbered markers in the order taken, key of times/positions
        //          0.6 Applications tab: live portal applications by case officer (opens on "your name" from Settings), sort + show/hide fields, add to today's/tomorrow's visits
        //          0.6.1 cog (Settings) and refresh icons in the title bars so "Applications" fits; applications sort newest first by default
        //          0.6.2 Visits is a calendar icon too; screen titles shrink to fit instead of being cut off
        //          0.6.3 sites visited with their PDF uploaded are ticked off the Applications list (Show/Hide to see them)
        //          0.7   site notes card on each site; notes printed in a box on the PDF front page (overflow carries on to the next page)
        //          0.7.1 references on My sites shrink to one line; long-press a visit in the calendar for a ✕ that removes it
        //          0.8   pre-apps (PRE/2026/00264): no portal lookup, address and description typed in, shown on the PDF
        //          0.9   modes (Planning / Building Control / Planning Enforcement, separate lists); updates from GitHub;
        //                About in Settings; release builds (not debuggable) signed with the Site Log key (rotated from the debug key)
        //          0.9.1 GitHub updates read /releases/latest (the list endpoint can lag on new repos)
        //          0.9.2 no crash when the shutter is tapped before the camera has started
        //          0.9.3 updates come only from GitHub Releases (no other release server)
        //          0.9.4 no explainer under the description box when adding a site by hand
        //          0.10  on-device AI for site notes: Tidy (Gemini Nano) and Dictate (on-device speech)
        versionCode = 18
        versionName = "0.10"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            // Left unsigned here: exportApk signs it with the Site Log release key (see below). Not debuggable.
            signingConfig = null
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
        unitTests.isReturnDefaultValues = true
    }
}

/**
 * ./gradlew exportApk  ->  releases/SiteLog-v<version>.apk
 * Builds the release APK (not debuggable) and signs it with the Site Log key from ~/.config/sitelog/signing.properties
 * (kept out of the project). The signature carries a rotation record from the old debug key, so phones that had a
 * debug-signed Site Log (Android 9+) take it as a normal update. Refuses to overwrite an existing version.
 */
tasks.register("exportApk") {
    dependsOn("assembleRelease")
    val versionName = android.defaultConfig.versionName
    val apkDir = layout.buildDirectory.dir("outputs/apk/release")
    val target = rootProject.layout.projectDirectory.file("releases/SiteLog-v$versionName.apk").asFile
    val buildTools = "${android.sdkDirectory}/build-tools/36.0.0"
    doLast {
        if (target.exists()) {
            throw GradleException(
                "releases/${target.name} already exists. Bump versionCode and versionName in app/build.gradle.kts first.",
            )
        }
        val propsFile = File(System.getProperty("user.home"), ".config/sitelog/signing.properties")
        if (!propsFile.exists()) throw GradleException("No signing key: ${propsFile.path} is missing (restore it from your backup).")
        val p = Properties().apply { propsFile.inputStream().use { load(it) } }
        val apk = apkDir.get().asFile.listFiles { f -> f.name.endsWith(".apk") }?.firstOrNull()
            ?: throw GradleException("No APK found in ${apkDir.get().asFile}")
        target.parentFile.mkdirs()
        val cmd = listOf(
            "$buildTools/apksigner", "sign",
            "--ks", p.getProperty("oldStoreFile"), "--ks-key-alias", p.getProperty("oldKeyAlias"), "--ks-pass", "pass:android",
            "--next-signer",
            "--ks", p.getProperty("storeFile"), "--ks-key-alias", p.getProperty("keyAlias"), "--ks-pass", "file:" + p.getProperty("passwordFile"),
            "--lineage", p.getProperty("lineage"),
            "--rotation-min-sdk-version", "28", "--v4-signing-enabled", "false",
            "--out", target.path, apk.path,
        )
        val proc = ProcessBuilder(cmd).redirectErrorStream(true).start()
        val out = proc.inputStream.bufferedReader().readText()
        if (proc.waitFor() != 0) { target.delete(); throw GradleException("apksigner failed:\n$out") }
        println("Exported ${target.relativeTo(rootProject.projectDir)} (release, Site Log key)")
    }
}

dependencies {
    val camerax = "1.4.1"
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.camera:camera-camera2:$camerax")
    implementation("androidx.camera:camera-lifecycle:$camerax")
    implementation("androidx.camera:camera-view:$camerax")
    implementation("androidx.exifinterface:exifinterface:1.3.7")
    implementation("io.coil-kt:coil-compose:2.7.0")
    // On-device AI (Gemini Nano through Android AICore): tidies site notes. Nothing leaves the phone.
    implementation("com.google.mlkit:genai-proofreading:1.0.0-beta1")
    implementation("com.google.mlkit:genai-rewriting:1.0.0-beta1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-guava:1.8.1")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
