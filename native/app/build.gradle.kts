import java.util.Properties

plugins { id("com.android.application"); id("org.jetbrains.kotlin.plugin.compose") }

// Signing material stays outside the repository and is never printed or bundled.
val releaseSigningPath=providers.environmentVariable("XACHET_SIGNING_PROPERTIES").orNull
val releaseKeys=Properties().apply {
    if(releaseSigningPath!=null)file(releaseSigningPath).inputStream().use(::load)
}
val releaseAbis=providers.gradleProperty("xachetReleaseAbis").orNull
    ?.split(',')?.map(String::trim)?.filter(String::isNotEmpty)
val platformPdfOnly = providers.gradleProperty("xachetPlatformPdfOnly")
    .map(String::toBooleanStrict).getOrElse(false)

if (platformPdfOnly) base.archivesName.set("app-api35")

android {
    namespace = "com.pluvist.sachet.next"
    compileSdk = 37
    defaultConfig {
        applicationId = "com.pluvist.xachet"
        minSdk = if (platformPdfOnly) 35 else 33
        targetSdk = 37
        versionCode = 62
        versionName = "0.19.86"
        buildConfigField("boolean", "BENCHMARK_FIXTURES", "false")
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    signingConfigs {
        if(releaseSigningPath!=null)create("xachetRelease") {
            storeFile=file(requireNotNull(releaseKeys.getProperty("storeFile")))
            storePassword=requireNotNull(releaseKeys.getProperty("storePassword"))
            keyAlias=requireNotNull(releaseKeys.getProperty("keyAlias"))
            keyPassword=requireNotNull(releaseKeys.getProperty("keyPassword"))
        }
    }
    buildTypes {
        debug { applicationIdSuffix = ".localtest" }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"),"proguard-rules.pro")
            if(releaseSigningPath!=null)signingConfig=signingConfigs.getByName("xachetRelease")
        }
        create("benchmark") {
            initWith(getByName("release"))
            buildConfigField("boolean", "BENCHMARK_FIXTURES", "true")
            applicationIdSuffix = ".benchmark"
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += "release"
        }
        // Daily preview uses the same optimized code as release while retaining the
        // existing preview package/data and its development signing certificate.
        create("preview") {
            initWith(getByName("release"))
            applicationIdSuffix = ".localtest"
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += "release"
        }
    }
    // Let ART map aligned DEX directly from the APK instead of storing a second expanded copy.
    packaging.dex.useLegacyPackaging = false
    // The app ships Chinese UI and uses the libraries' English fallback.
    androidResources.localeFilters += setOf("zh", "en")
    packaging.resources.excludes += setOf(
        "DebugProbesKt.bin",
        // Transcript extraction opens PDFs without a private key. These optional PQC tables
        // are used only by Bouncy Castle's Picnic and SIKE algorithms.
        "org/bouncycastle/pqc/crypto/picnic/*.properties",
        "org/bouncycastle/pqc/crypto/sike/*.properties",
    )
    if(releaseAbis!=null)splits { abi {
        isEnable=true
        reset()
        include(*releaseAbis.toTypedArray())
        isUniversalApk=false
    } }
    buildFeatures { compose = true; buildConfig = true }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_21; targetCompatibility = JavaVersion.VERSION_21 }
    testOptions { unitTests.isReturnDefaultValues = true }
    sourceSets.getByName("main").kotlin.directories.add(
        if (platformPdfOnly) "src/pdfPlatform/kotlin" else "src/pdfCompat/kotlin",
    )
    sourceSets.getByName("main").assets.directories.add(layout.buildDirectory.dir("generated/legal-assets").get().asFile.path)
}
tasks.matching{it.name=="packageRelease"}.configureEach {
    doFirst{check(releaseSigningPath!=null){"Release packaging requires XACHET_SIGNING_PROPERTIES."}}
}
val prepareLegalAssets=tasks.register<Copy>("prepareLegalAssets") {
    from(rootProject.file("../LICENSE"),rootProject.file("../LICENSE-MIT"),rootProject.file("../THIRD_PARTY_NOTICES.md"))
    into(layout.buildDirectory.dir("generated/legal-assets/legal"))
}
tasks.named("preBuild").configure{dependsOn(prepareLegalAssets)}
if (!platformPdfOnly) apply(from = rootProject.file("pdfbox-assets.gradle"))
dependencies {
    implementation(platform("androidx.compose:compose-bom:2026.09.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.animation:animation")
    implementation("androidx.compose.material3:material3:1.5.0-rc01")
    implementation("androidx.compose.material3:material3-window-size-class:1.5.0-rc01")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.graphics:graphics-shapes:1.1.0")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.11.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.0")
    implementation("org.jsoup:jsoup:1.22.1")
    implementation("com.google.re2j:re2j:1.8")
    implementation("com.google.errorprone:error_prone_annotations:2.36.0")
    implementation("com.google.code.findbugs:jsr305:3.0.2")
    testImplementation(platform("androidx.compose:compose-bom:2026.09.00"))
    testImplementation("androidx.compose.ui:ui")
    testImplementation("androidx.compose.animation:animation-core")
    testImplementation("androidx.compose.material3:material3:1.5.0-rc01")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20250517")
}
