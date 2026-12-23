plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val keystorePath: String? = System.getenv("WN_KEYSTORE")
val appVersionName: String = (project.findProperty("versionName") as String?) ?: "0.1.0-dev"
val appVersionCode: Int = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()

android {
    namespace = "de.kirakodo.weathernow"
    compileSdk = 36
    // NDK nur fürs Auslesen der Debug-Symbole; CI gibt die installierte Version mit (-PndkVersion=…)
    (project.findProperty("ndkVersion") as String?)?.let { ndkVersion = it }

    defaultConfig {
        applicationId = "de.kirakodo.weathernow"
        minSdk = 26
        targetSdk = 34   // GitHub-APK bleibt wie bisher (Play-Protect-geprüft); Play-Version: siehe productFlavors
        versionCode = appVersionCode
        versionName = appVersionName
    }

    signingConfigs {
        if (keystorePath != null && file(keystorePath).exists()) {
            create("release") {
                storeFile = file(keystorePath)
                storePassword = System.getenv("WN_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("WN_KEY_ALIAS")
                keyPassword = System.getenv("WN_KEY_PASSWORD")
            }
        }
    }

    // github = APK für GitHub-Releases (eigener Updater), play = App-Bundle für Google Play,
    // galaxy = APK für den Samsung Galaxy Store. play und galaxy: ohne Updater und Sonderberechtigungen (Quellordner src/store).
    flavorDimensions += "store"
    productFlavors {
        create("github") {
            dimension = "store"
            buildConfigField("boolean", "IS_STORE", "false")
            buildConfigField("String", "STORE_NAME", "\"GitHub\"")
            buildConfigField("String", "STORE_APP_URI", "\"https://github.com/Kirakodo/WeatherNow/releases/latest\"")
            buildConfigField("String", "STORE_WEB_URL", "\"https://github.com/Kirakodo/WeatherNow/releases/latest\"")
        }
        create("play") {
            dimension = "store"
            targetSdk = 36   // Pflicht für neue Apps im Play Store
            buildConfigField("boolean", "IS_STORE", "true")
            buildConfigField("String", "STORE_NAME", "\"Play Store\"")
            buildConfigField("String", "STORE_APP_URI", "\"market://details?id=de.kirakodo.weathernow\"")
            buildConfigField("String", "STORE_WEB_URL", "\"https://play.google.com/store/apps/details?id=de.kirakodo.weathernow\"")
        }
        create("galaxy") {
            dimension = "store"
            targetSdk = 36
            buildConfigField("boolean", "IS_STORE", "true")
            buildConfigField("String", "STORE_NAME", "\"Galaxy Store\"")
            buildConfigField("String", "STORE_APP_URI", "\"samsungapps://ProductDetail/de.kirakodo.weathernow\"")
            buildConfigField("String", "STORE_WEB_URL", "\"https://galaxystore.samsung.com/detail/de.kirakodo.weathernow\"")
        }
    }
    sourceSets {
        getByName("play").java.srcDir("src/store/java")
        getByName("galaxy").java.srcDir("src/store/java")
    }

    buildTypes {
        release {
            // R8 nur für das Play-Bundle (eigener Gradle-Aufruf mit -Pminify=true): Mapping-Datei landet
            // automatisch im AAB. Die GitHub-APK bleibt unverändert ohne R8.
            isMinifyEnabled = project.findProperty("minify") == "true"
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Native Debug-Symbole (Bibliotheken) ins AAB, damit Play Abstürze lesbar zeigt
            ndk { debugSymbolLevel = "SYMBOL_TABLE" }
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }
    // Galaxy-Store-APK: eigener Schlüssel, falls in CI hinterlegt (WN_GALAXY_KEYSTORE), sonst derselbe wie oben.
    // Samsung signiert nicht neu: der Schlüssel der ersten Einreichung muss für immer bleiben.
    val galaxyKeystore: String? = System.getenv("WN_GALAXY_KEYSTORE")
    if (galaxyKeystore != null && file(galaxyKeystore).exists()) {
        signingConfigs.create("galaxy") {
            storeFile = file(galaxyKeystore)
            storePassword = System.getenv("WN_GALAXY_KEYSTORE_PASSWORD")
            keyAlias = System.getenv("WN_GALAXY_KEY_ALIAS")
            keyPassword = System.getenv("WN_GALAXY_KEY_PASSWORD")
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
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.work:work-runtime-ktx:2.10.0")
    implementation("androidx.glance:glance-appwidget:1.1.1")
    implementation("androidx.datastore:datastore-preferences:1.1.1")
    implementation("org.osmdroid:osmdroid-android:6.1.20")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}

// Galaxy-Schlüssel (falls vorhanden) für die Galaxy-Variante setzen; der Build-Typ würde den Flavor sonst überstimmen
androidComponents {
    onVariants(selector().withFlavor("store" to "galaxy")) { variant ->
        android.signingConfigs.findByName("galaxy")?.let { variant.signingConfig.setConfig(it) }
    }
}

// Die androidx-Bibliotheken (graphics.path, datastore) kommen schon ohne Debug-Infos. AGP legt dann gar keine
// Symboldatei ins AAB, und die Play Console warnt. Darum die (gestrippten) .so selbst als Symboldatei beilegen:
// sie tragen Build-ID und Export-Symbole, das reicht Play für die Zuordnung von Absturzberichten.
tasks.matching { it.name == "extractPlayReleaseNativeSymbolTables" }.configureEach {
    doLast {
        val libs = layout.buildDirectory.dir("intermediates/merged_native_libs/playRelease/mergePlayReleaseNativeLibs/out/lib").get().asFile
        val out = outputs.files.files.first { it.isDirectory || !it.exists() }
        libs.listFiles()?.forEach { abi ->
            abi.listFiles { f -> f.name.endsWith(".so") }?.forEach { so ->
                val target = File(out, "${abi.name}/${so.name}.sym")
                if (!target.exists()) so.copyTo(target)
            }
        }
    }
}
