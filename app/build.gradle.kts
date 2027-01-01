import java.security.MessageDigest
import java.util.Properties
import java.util.zip.ZipFile
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.tukaani.xz.ARM64Options
import org.tukaani.xz.ARMThumbOptions
import org.tukaani.xz.FilterOptions
import org.tukaani.xz.LZMA2Options
import org.tukaani.xz.XZOutputStream

plugins {
    id("com.android.application")
    id("androidx.baselineprofile")
    alias(libs.plugins.hilt)
    alias(libs.plugins.kotlin.ksp)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.kotlin.serialization)
}

val hasGoogleServicesConfig = file("google-services.json").exists()

// The commit this APK is built from, and whether the working tree held anything git does not
// (edits or untracked files). Every APK names the exact source it corresponds to: GPL-3.0
// section 6 asks for that source, and a build from a dirty tree matches no commit.
// See docs/LICENSE_COMPLIANCE.md, "Exact APK/source matching".
fun gitOutput(vararg args: String): String? = runCatching {
    providers.exec {
        commandLine("git", *args)
        isIgnoreExitValue = true
    }.standardOutput.asText.get().trim()
}.getOrNull()
val gitCommit: String = gitOutput("rev-parse", "HEAD")?.takeIf { it.matches(Regex("[0-9a-f]{40}")) } ?: "unknown"
val gitTreeDirty: Boolean = gitOutput("status", "--porcelain")?.isNotEmpty() ?: true

// The public source location (gradle.properties `sanayu.sourceCodeUrl`). Anything that is not an
// https:// URL counts as unset, and the app then says the link is not published yet.
val sourceCodeUrl: String = (project.findProperty("sanayu.sourceCodeUrl") as String?)
    .orEmpty().trim().takeIf { it.startsWith("https://") }.orEmpty()

if (hasGoogleServicesConfig) {
    apply(plugin = "com.google.gms.google-services")
    apply(plugin = "com.google.firebase.crashlytics")
}

android {
    namespace = "com.sanayu.music"
    compileSdk = 36
    ndkVersion = "27.1.12297006"


    defaultConfig {
        applicationId = "com.sanayu.app"
        minSdk = 26
        targetSdk = 36
        versionCode = 172
        versionName = "1.1.8"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables.useSupportLibrary = true

        // Sanayu's own Discord application: public client, PKCE, no secret.
        val discordApplicationId = "1549351860807270513"
        val discordApplicationIdLong = 1549351860807270513L
        val discordRedirectScheme = "discord-$discordApplicationId"

        buildConfigField("String", "DISCORD_APPLICATION_ID", "\"$discordApplicationId\"")
        buildConfigField("long", "DISCORD_APPLICATION_ID_LONG", "${discordApplicationIdLong}L")
        buildConfigField("String", "DISCORD_REDIRECT_SCHEME", "\"$discordRedirectScheme\"")
        manifestPlaceholders["discordRedirectScheme"] = discordRedirectScheme

        // Sanayu Together's room server (server/together). Set `sanayu.together.url` in
        // gradle.properties once it is deployed; users can also override it in Settings.
        val togetherUrl = (project.findProperty("sanayu.together.url") as String?).orEmpty().trimEnd('/')
        buildConfigField("String", "TOGETHER_SERVER_URL", "\"$togetherUrl\"")
        // Its links open in the app. Without a server the manifest names a host that can't exist.
        manifestPlaceholders["togetherHost"] = togetherUrl.substringAfter("://", "").substringBefore('/').substringBefore(':').ifEmpty { "together.invalid" }

        // The accounts, friends and shared-playlist server (server/src). Empty: those features are off.
        val socialUrl = (project.findProperty("sanayu.social.url") as String?).orEmpty().trimEnd('/')
        buildConfigField("String", "SOCIAL_SERVER_URL", "\"$socialUrl\"")

        // GitHub "owner/repo" whose releases this app updates from. Empty: it never checks.
        val updateRepository = (project.findProperty("sanayu.updateRepository") as String?).orEmpty().trim()
        buildConfigField("String", "UPDATE_REPOSITORY", "\"$updateRepository\"")

        // Shown in Settings > About, so a user can find the source of exactly this build.
        buildConfigField("String", "SOURCE_CODE_URL", "\"$sourceCodeUrl\"")
        buildConfigField("String", "GIT_COMMIT", "\"$gitCommit\"")
        buildConfigField("boolean", "GIT_TREE_DIRTY", "$gitTreeDirty")

        // last.fm only signs in apps it knows, so its key comes from local.properties or ci, never the source
        val localProps = Properties().apply {
            rootProject.file("local.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
        }
        val lastFmKey = localProps.getProperty("LASTFM_API_KEY") ?: System.getenv("LASTFM_API_KEY") ?: ""
        val lastFmSecret = localProps.getProperty("LASTFM_SECRET") ?: System.getenv("LASTFM_SECRET") ?: ""
        buildConfigField("String", "LASTFM_API_KEY", "\"$lastFmKey\"")
        buildConfigField("String", "LASTFM_SECRET", "\"$lastFmSecret\"")

        // Optional opt-in MovieBox provider configuration (disabled by default; no credentials hardcoded).
        val movieBoxEnabled = (localProps.getProperty("MOVIEBOX_ENABLED")
            ?: (project.findProperty("sanayu.moviebox.enabled") as String?)
            ?: "false").equals("true", ignoreCase = true)
        val movieBoxH5BaseUrl = (localProps.getProperty("MOVIEBOX_H5_BASE_URL")
            ?: (project.findProperty("sanayu.moviebox.h5BaseUrl") as String?)
            ?: "https://h5-api.aoneroom.com/wefeed-h5api-bff").trimEnd('/')
        val movieBoxPrimaryApiBaseUrl = (localProps.getProperty("MOVIEBOX_PRIMARY_API_BASE_URL")
            ?: (project.findProperty("sanayu.moviebox.primaryApiBaseUrl") as String?)
            ?: "https://api.aoneroom.com").trimEnd('/')
        val movieBoxEnv = (localProps.getProperty("MOVIEBOX_ENV")
            ?: (project.findProperty("sanayu.moviebox.env") as String?)
            ?: "PRODUCTION").trim().uppercase()
        buildConfigField("boolean", "MOVIEBOX_ENABLED", "$movieBoxEnabled")
        buildConfigField("String", "MOVIEBOX_H5_BASE_URL", "\"$movieBoxH5BaseUrl\"")
        buildConfigField("String", "MOVIEBOX_PRIMARY_API_BASE_URL", "\"$movieBoxPrimaryApiBaseUrl\"")
        buildConfigField("String", "MOVIEBOX_ENV", "\"$movieBoxEnv\"")
        val movieBoxBackendUrl = (localProps.getProperty("MOVIEBOX_BACKEND_URL")
            ?: (project.findProperty("sanayu.moviebox.backendUrl") as String?)
            ?: "").trim().trimEnd('/')
        val movieBoxBackendAllowLoopback = (localProps.getProperty("MOVIEBOX_BACKEND_ALLOW_LOOPBACK_HTTP")
            ?: (project.findProperty("sanayu.moviebox.allowLoopbackHttp") as String?)
            ?: "false").equals("true", ignoreCase = true)
        buildConfigField("String", "MOVIEBOX_BACKEND_URL", "\"$movieBoxBackendUrl\"")
        buildConfigField("boolean", "MOVIEBOX_BACKEND_ALLOW_LOOPBACK_HTTP", "$movieBoxBackendAllowLoopback")

        // Authorized Gateway, Guest Auth, GSLB, and Media API configuration.
        // Values are supplied via environment variables or local.properties; never hardcoded.
        fun configValue(key: String, default: String = ""): String =
            (System.getenv(key)?.takeIf { it.isNotBlank() }
                ?: localProps.getProperty(key)?.takeIf { it.isNotBlank() }
                ?: default).trim()
        fun quoted(value: String): String =
            "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n").replace("\r", "") + "\""

        val gatewaySecret = configValue("GATEWAY_SECRET")
        val gatewayAppId = configValue("GATEWAY_APP_ID")
        val gatewayBaseUrl = configValue("GATEWAY_BASE_URL").trimEnd('/')
        val gatewayRegion = configValue("GATEWAY_REGION")
        val gatewayKeyId = configValue("GATEWAY_KEY_ID", "primary")
        val gatewaySigningEnabled = configValue("GATEWAY_SIGNING_ENABLED", "false").equals("true", ignoreCase = true)

        buildConfigField("String", "GATEWAY_SECRET", quoted(gatewaySecret))
        buildConfigField("String", "GATEWAY_APP_ID", quoted(gatewayAppId))
        buildConfigField("String", "GATEWAY_BASE_URL", quoted(gatewayBaseUrl))
        buildConfigField("String", "GATEWAY_REGION", quoted(gatewayRegion))
        buildConfigField("String", "GATEWAY_KEY_ID", quoted(gatewayKeyId))
        buildConfigField("boolean", "GATEWAY_SIGNING_ENABLED", "$gatewaySigningEnabled")

        buildConfigField("String", "GUEST_AUTH_LOGIN_PATH", quoted(configValue("GUEST_AUTH_LOGIN_PATH")))
        buildConfigField("String", "GUEST_AUTH_REFRESH_PATH", quoted(configValue("GUEST_AUTH_REFRESH_PATH")))
        buildConfigField("String", "GUEST_AUTH_LOGOUT_PATH", quoted(configValue("GUEST_AUTH_LOGOUT_PATH")))

        buildConfigField("String", "GSLB_DISCOVERY_URLS", quoted(configValue("GSLB_DISCOVERY_URLS")))
        buildConfigField("String", "GSLB_FALLBACK_DOMAINS", quoted(configValue("GSLB_FALLBACK_DOMAINS")))
        buildConfigField("String", "GSLB_LANGUAGE", quoted(configValue("GSLB_LANGUAGE", "en")))
        buildConfigField("String", "GSLB_HEALTH_CHECK_PATH", quoted(configValue("GSLB_HEALTH_CHECK_PATH")))

        buildConfigField("String", "MEDIA_API_HOME_PATH", quoted(configValue("MEDIA_API_HOME_PATH")))
        buildConfigField("String", "MEDIA_API_MOVIE_CATEGORIES_PATH", quoted(configValue("MEDIA_API_MOVIE_CATEGORIES_PATH")))
        buildConfigField("String", "MEDIA_API_SERIES_CATEGORIES_PATH", quoted(configValue("MEDIA_API_SERIES_CATEGORIES_PATH")))
        buildConfigField("String", "MEDIA_API_CATEGORY_ITEMS_PATH", quoted(configValue("MEDIA_API_CATEGORY_ITEMS_PATH")))
        buildConfigField("String", "MEDIA_API_SEARCH_PATH", quoted(configValue("MEDIA_API_SEARCH_PATH")))
        buildConfigField("String", "MEDIA_API_MOVIE_DETAIL_PATH", quoted(configValue("MEDIA_API_MOVIE_DETAIL_PATH")))
        buildConfigField("String", "MEDIA_API_SERIES_DETAIL_PATH", quoted(configValue("MEDIA_API_SERIES_DETAIL_PATH")))
        buildConfigField("String", "MEDIA_API_SEASONS_PATH", quoted(configValue("MEDIA_API_SEASONS_PATH")))
        buildConfigField("String", "MEDIA_API_EPISODES_PATH", quoted(configValue("MEDIA_API_EPISODES_PATH")))
        buildConfigField("String", "MEDIA_API_PLAYBACK_PATH", quoted(configValue("MEDIA_API_PLAYBACK_PATH")))
        buildConfigField("String", "MEDIA_API_SUBTITLES_PATH", quoted(configValue("MEDIA_API_SUBTITLES_PATH")))
        buildConfigField("String", "MEDIA_API_WATCH_HISTORY_PATH", quoted(configValue("MEDIA_API_WATCH_HISTORY_PATH")))
        buildConfigField("String", "MEDIA_API_WATCH_PROGRESS_PATH", quoted(configValue("MEDIA_API_WATCH_PROGRESS_PATH")))
        buildConfigField("String", "MEDIA_API_WATCHLIST_PATH", quoted(configValue("MEDIA_API_WATCHLIST_PATH")))
        buildConfigField("String", "MEDIA_API_CONTINUE_WATCHING_PATH", quoted(configValue("MEDIA_API_CONTINUE_WATCHING_PATH")))
    }


    flavorDimensions += listOf("abi", "variant")
    productFlavors {
        // FOSS variant (default) - F-Droid compatible, no Google Play Services
        create("foss") {
            dimension = "variant"
            isDefault = true
        }

        // GMS variant - Google sign-in, Firebase and Cronet (requires Google Play Services)
        create("gms") {
            dimension = "variant"
        }

        create("universal") {
            dimension = "abi"
            buildConfigField("String", "ARCHITECTURE", "\"universal\"")
        }
        create("arm64") {
            dimension = "abi"
            buildConfigField("String", "ARCHITECTURE", "\"arm64\"")
            ndk { abiFilters.add("arm64-v8a") }
        }
        create("armeabi") {
            dimension = "abi"
            buildConfigField("String", "ARCHITECTURE", "\"armeabi\"")
            ndk { abiFilters.add("armeabi-v7a") }
        }
        create("x86") {
            dimension = "abi"
            buildConfigField("String", "ARCHITECTURE", "\"x86\"")
            ndk { abiFilters.add("x86") }
        }
        create("x86_64") {
            dimension = "abi"
            buildConfigField("String", "ARCHITECTURE", "\"x86_64\"")
            ndk { abiFilters.add("x86_64") }
        }
    }

    signingConfigs {
        // Sanayu's own release key. CI decodes it from the SANAYU_KEYSTORE_BASE64 secret; locally, set
        // SANAYU_KEYSTORE_PATH and SANAYU_KEYSTORE_PASSWORD. Without them, release builds stop at signing.
        create("release") {
            System.getenv("SANAYU_KEYSTORE_PATH")?.takeIf { it.isNotBlank() }?.let { storeFile = file(it) }
            storePassword = System.getenv("SANAYU_KEYSTORE_PASSWORD")
            keyAlias = "sanayu-release"
            // PKCS12 keystores have one password for the store and the key.
            keyPassword = System.getenv("SANAYU_KEYSTORE_PASSWORD")
        }
        getByName("debug") {
            keyAlias = "androiddebugkey"
            keyPassword = "android"
            storePassword = "android"
            storeFile = file("${System.getProperty("user.home")}/.android/debug.keystore")
        }
    }

    buildTypes {
        release {
            // Notifications need an app id that app/google-services.json knows. Phones only update an
            // app with the same id, so keep the suffix the first release had.
            providers.gradleProperty("sanayu.release.suffix").orNull?.let { applicationIdSuffix = it }
            isMinifyEnabled = true
            isShrinkResources = true
            isCrunchPngs = false
            isDebuggable = false
            signingConfig = signingConfigs.getByName("release")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            buildConfigField("String", "ARCHITECTURE", "\"release\"")
        }
        debug {
            applicationIdSuffix = ".debug"
            isDebuggable = true
            signingConfig = signingConfigs.getByName("debug")
            buildConfigField("String", "ARCHITECTURE", "\"debug\"")
        }
    }

    compileOptions {
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    kotlin {
        jvmToolchain(21)
        compilerOptions {
            freeCompilerArgs.add("-Xannotation-default-target=param-property")
            jvmTarget.set(JvmTarget.JVM_21)
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    lint {
        lintConfig = file("lint.xml")
        warningsAsErrors = false
        abortOnError = false
        checkDependencies = false
    }

    androidResources {
        generateLocaleConfig = true
        // The languages this app is translated into. Libraries bring forty more, which would show
        // a few words of theirs in a language the rest of the app doesn't have.
        localeFilters += listOf(
            "ar", "as", "az", "b+sr+Latn", "be", "bg", "bn", "bn-rIN", "bs", "ca", "cs", "de",
            "el", "en", "en-rCA", "es", "es-rUS", "et", "eu", "fa", "fi", "fil", "fr", "ga",
            "hi", "hr", "hu", "in", "it", "iw", "ja", "km", "ko", "lt", "mfe", "ml",
            "ms", "nb-rNO", "nl", "nn", "pa", "pl", "pt", "pt-rBR", "ro", "ru", "sk", "sl",
            "sv", "ta", "te", "th", "tr", "uk", "vi", "wae", "zh-rCN", "zh-rTW",
        )
    }

    packaging {
        jniLibs {
            useLegacyPackaging = true
            keepDebugSymbols += listOf(
                "**/libandroidx.graphics.path.so",
                "**/libdatastore_shared_counter.so"
            )
        }
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
            excludes += "META-INF/NOTICE.md"
            excludes += "META-INF/CONTRIBUTORS.md"
            excludes += "META-INF/LICENSE.md"
            excludes += "META-INF/INDEX.LIST"
            excludes += "META-INF/io.netty.versions.properties"
            excludes += "META-INF/DEPENDENCIES"
            excludes += "org/bouncycastle/pqc/legacy/picnic/*.properties"
            // Sources of generated code and what only kotlin-reflect reads: nothing opens them in an app.
            excludes += "**/*.proto"
            excludes += "kotlin/**"
            excludes += "META-INF/*.version"
            excludes += "META-INF/*.kotlin_module"
        }
    }
}

baselineProfile {
    // One profile for every flavor, kept in src/main/generated/baselineProfiles. It is produced
    // on purpose with a generate…BaselineProfile task, never as a side effect of a release build.
    mergeIntoMain = true
    automaticGenerationDuringBuild = false
}

// benchmarkRelease and nonMinifiedRelease are created by the Baseline Profile plugin as copies of
// release. Release is signed with a keystore only CI has, so these two measurement-only build
// types are debug-signed; release itself is unchanged.
// `-Psanayu.measure.suffix=.debug` installs them under that suffix instead of over the real app:
// release-speed code on a phone whose com.sanayu.music must not be replaced (debuggable builds
// run largely interpreted, which inflates every UI-thread measurement).
val measureSuffix = providers.gradleProperty("sanayu.measure.suffix").orNull
androidComponents {
    onVariants(selector().withBuildType("benchmarkRelease")) { variant ->
        variant.signingConfig.setConfig(android.signingConfigs.getByName("debug"))
        measureSuffix?.let { variant.applicationId.set("com.sanayu.app$it") }
    }
    onVariants(selector().withBuildType("nonMinifiedRelease")) { variant ->
        variant.signingConfig.setConfig(android.signingConfigs.getByName("debug"))
        measureSuffix?.let { variant.applicationId.set("com.sanayu.app$it") }
    }
}

// Benchmark builds must never upload their R8 mappings to the production Crashlytics project.
tasks.configureEach {
    if (name.startsWith("uploadCrashlyticsMappingFile") &&
        (name.endsWith("BenchmarkRelease") || name.endsWith("NonMinifiedRelease"))
    ) {
        enabled = false
    }
}

ksp {
}

tasks.withType<org.jetbrains.kotlin.gradle.tasks.KotlinCompile>().configureEach {
    compilerOptions {
        freeCompilerArgs.addAll(
            "-opt-in=kotlin.RequiresOptIn"
        )
        suppressWarnings.set(false)
    }
}

// The licence files travel inside every APK: the repository's own LICENSE, NOTICE and the licence
// inventory in licenses/ (bundled.json, dependencies.json, the licence texts and the verbatim
// third-party notices) are copied into the assets at build time, so each copy of the app carries
// the notices its components require. The app shows none of it; About links to the repository.
// overrides.json is input to the inventory script only, so it stays out of the APK.
abstract class CopyLegalDocs : DefaultTask() {
    @get:InputFile
    abstract val license: RegularFileProperty

    @get:InputFile
    abstract val notice: RegularFileProperty

    @get:InputDirectory
    abstract val licenses: DirectoryProperty

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun copy() {
        val legal = outputDir.get().asFile.resolve("legal")
        legal.deleteRecursively()
        legal.mkdirs()
        license.get().asFile.copyTo(legal.resolve("LICENSE"), overwrite = true)
        notice.get().asFile.copyTo(legal.resolve("NOTICE"), overwrite = true)
        licenses.get().asFile.copyRecursively(legal.resolve("licenses"), overwrite = true)
        legal.resolve("licenses/overrides.json").delete()
    }
}

val copyLegalDocs = tasks.register<CopyLegalDocs>("copyLegalDocs") {
    license.set(rootProject.layout.projectDirectory.file("LICENSE"))
    notice.set(rootProject.layout.projectDirectory.file("NOTICE"))
    licenses.set(rootProject.layout.projectDirectory.dir("licenses"))
}

// Run before an APK is published (docs/LICENSE_COMPLIANCE.md, "Source-code distribution"): the build
// must name a public source URL and come from a committed tree, so the published commit is exactly
// the source of the APK. It checks only; it never builds, tags or publishes anything.
tasks.register("verifyReleaseSource") {
    val url = sourceCodeUrl
    val commit = gitCommit
    val dirty = gitTreeDirty
    doLast {
        val problems = buildList {
            if (url.isEmpty()) add("sanayu.sourceCodeUrl in gradle.properties is not a public https:// URL")
            if (commit == "unknown") add("the git commit could not be read")
            if (dirty) add("the working tree has uncommitted or untracked changes, so no commit matches this build")
        }
        if (problems.isNotEmpty()) {
            throw GradleException("Not ready to publish an APK:\n - " + problems.joinToString("\n - "))
        }
        logger.lifecycle("Source for this build: $url at commit $commit")
    }
}

androidComponents {
    onVariants { variant ->
        variant.sources.assets?.addGeneratedSourceDirectory(copyLegalDocs, CopyLegalDocs::outputDir)
    }
}

// WebRTC's native library is a quarter of what a call-capable APK weighs. The APKs for one processor
// name it in assets/calls.txt instead of carrying it, and call/CallLibrary.kt fetches it from the
// release scripts/release.sh publishes: build/outputs/calls/calls-<abi>.xz. The universal APK has it inside.
// `-Psanayu.calls.url=` takes it from somewhere else, to try a build that isn't published.
abstract class PackCallLibrary : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val aar: ConfigurableFileCollection

    @get:Input
    abstract val abi: Property<String>

    @get:Input
    abstract val url: Property<String>

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @get:OutputFile
    abstract val packed: RegularFileProperty

    @TaskAction
    fun pack() {
        val target = packed.get().asFile
        val arm64 = abi.get() == "arm64-v8a"
        val code: FilterOptions = if (arm64) ARM64Options() else ARMThumbOptions()
        // What unpacking it needs in memory is the size of the dictionary.
        val words = LZMA2Options(9).apply {
            dictSize = 8 shl 20
            if (arm64) setLcLp(2, 2)
            niceLen = 273
        }
        ZipFile(aar.singleFile).use { zip ->
            val library = zip.getEntry("jni/${abi.get()}/libjingle_peerconnection_so.so") ?: error("no WebRTC for ${abi.get()}")
            XZOutputStream(target.outputStream().buffered(), arrayOf(code, words)).use { out ->
                zip.getInputStream(library).use { it.copyTo(out) }
            }
        }
        val sha256 = MessageDigest.getInstance("SHA-256").digest(target.readBytes()).joinToString("") { "%02x".format(it) }
        val assets = outputDir.get().asFile.apply { deleteRecursively(); mkdirs() }
        assets.resolve("calls.txt").writeText("$sha256\n${url.get()}/${target.name}\n")
    }
}

val webrtcAar = configurations.detachedConfiguration(dependencies.create("${libs.webrtc.get()}@aar")).apply { isTransitive = false }
androidComponents {
    onVariants { variant ->
        val abi = when (variant.productFlavors.first { it.first == "abi" }.second) {
            "arm64" -> "arm64-v8a"
            "armeabi" -> "armeabi-v7a"
            else -> return@onVariants
        }
        val repository = (project.findProperty("sanayu.updateRepository") as String?).orEmpty().trim()
        val published = "https://github.com/$repository/releases/download/v${android.defaultConfig.versionName}"
        val name = variant.name.replaceFirstChar(Char::uppercase)
        val pack = tasks.register<PackCallLibrary>("packCallLibrary$name") {
            aar.from(webrtcAar)
            this.abi.set(abi)
            url.set(providers.gradleProperty("sanayu.calls.url").orElse(published))
            packed.set(layout.buildDirectory.file("outputs/calls/${variant.name}/calls-$abi.xz"))
        }
        variant.sources.assets?.addGeneratedSourceDirectory(pack, PackCallLibrary::outputDir)
        variant.packaging.jniLibs.excludes.add("**/libjingle_peerconnection_so.so")
    }
}

dependencies {
    implementation(project(":core"))
    implementation(project(":playback"))



    // Firebase - GMS flavor only (excluded from F-Droid / FOSS builds)
    "gmsImplementation"(platform(libs.firebase.bom))
    "gmsImplementation"(libs.firebase.analytics)
    "gmsImplementation"(libs.firebase.crashlytics)
    // "Your partner is listening" (partner/PartnerPush.kt in the gms source set)
    "gmsImplementation"(libs.firebase.messaging)

    // Sign in with Google for Sanayu social (social/GoogleSignIn.kt in the gms source set)
    "gmsImplementation"(libs.credentials)
    "gmsImplementation"(libs.credentials.play.services.auth)
    "gmsImplementation"(libs.googleid)


    implementation(libs.guava)
    implementation(libs.coroutines.guava)

    implementation(libs.activity)
    implementation(libs.hilt.navigation)
    implementation(libs.navigation.compose)
    implementation(libs.datastore)

    implementation(libs.compose.runtime)
    implementation(libs.compose.foundation)
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.util)
    implementation(libs.compose.ui.tooling)
    implementation(libs.compose.animation)
    implementation(libs.compose.reorderable)

    implementation(libs.viewmodel)
    implementation(libs.viewmodel.compose)
    implementation(libs.lifecycle.process)

    implementation(libs.material3)
    implementation(libs.androidx.adaptive)
    implementation(libs.androidx.adaptive.layout)
    implementation(libs.androidx.adaptive.navigation)
    implementation(libs.palette)
    implementation(libs.materialKolor)

    implementation(libs.appcompat)

    implementation(libs.coil)
    implementation(libs.coil.network.okhttp)

    implementation(libs.shimmer)

    implementation(libs.media3)
    implementation(libs.media3.session)
    implementation(libs.media3.ui)
    // Puts a photo or video, the words and a song together into one video (Studio).
    implementation(libs.media3.transformer)
    implementation(libs.media3.effect)
    implementation(libs.media3.okhttp)

    // HTTP/3 (QUIC) for stream traffic, through the Cronet that Play Services ships
    // (playback/CronetTransport.kt in the gms source set). FOSS builds stay on OkHttp.
    "gmsImplementation"(libs.media3.cronet)
    "gmsImplementation"(libs.play.services.cronet)

    implementation(libs.room.runtime)

    implementation(libs.room.ktx)

    implementation(libs.hilt)
    ksp(libs.hilt.compiler)

    implementation(project(":youtube"))
    implementation(project(":lyrics"))
    implementation(project(":lyrics-kugou"))
    implementation(project(":lyrics-lrclib"))
    implementation(project(":lyrics-better"))
    implementation(project(":lyrics-simpmusic"))
    implementation(project(":lyrics-youlyplus"))
    implementation(project(":artwork-motion"))
    implementation(project(":recognition"))
    implementation(project(":artwork-artist"))
    implementation(project(":cinema"))
    implementation(project(":artwork-apple"))
    implementation(project(":lyrics-paxsenix"))
    implementation(project(":lyrics-unison"))


    implementation(libs.ktor.client.core)
    implementation(libs.ktor.client.okhttp)
    implementation(libs.ktor.client.content.negotiation)
    implementation(libs.ktor.serialization.json)

    // QR codes for Listen Together invites
    implementation(libs.zxing.core)

    // Voice and video calls between partners (call/): WebRTC, built from Google's source
    implementation(libs.webrtc)

    coreLibraryDesugaring(libs.desugaring)
    testImplementation(libs.junit)
    testImplementation(libs.quickjs.kt.jvm)
    testImplementation(libs.coroutines.test)
    // Compose tests that draw a screen on a device (app/src/androidTest); the manifest
    // artifact gives debug builds the empty activity those tests draw in.
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation("androidx.compose.ui:ui-test-junit4:${libs.versions.compose.get()}")
    // The Espresso that Compose's test rule pulls in by default cannot inject input on Android 16.
    androidTestImplementation("androidx.test.espresso:espresso-core:3.7.0")
    debugImplementation("androidx.compose.ui:ui-test-manifest:${libs.versions.compose.get()}")
    implementation(libs.timber)
    implementation(libs.smoothCorner)
    implementation("androidx.compose.material:material-icons-extended:1.7.8")
    implementation(libs.work.runtime.ktx)
    implementation(libs.androidx.core.splashscreen)
    // MP3 export and ringtones
    implementation(project(":mp3"))
    // Unpacks the call library (call/CallLibrary.kt)
    implementation(libs.xz)
    implementation(libs.quickjs.kt)

    // Installs the bundled baseline profile on sideloaded installs; Play installs it itself.
    implementation(libs.profileinstaller)
    "baselineProfile"(project(":baselineprofile"))

}
