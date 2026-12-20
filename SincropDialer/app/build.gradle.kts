import java.net.URI
import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val localProps = Properties().apply {
    val f = rootProject.file("local.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}

android {
    namespace = "com.sincrop.dialer"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.sincrop.dialer"
        minSdk = 29
        targetSdk = 34
        versionCode = 4
        versionName = "0.4.0"
        buildConfigField("String", "SINCROP_URL", "\"${localProps.getProperty("sincrop.url", "")}\"")
        buildConfigField("String", "SINCROP_KEY", "\"${localProps.getProperty("sincrop.key", "")}\"")
        // Firebase (notifiche push): valori presi da local.properties, non dal repository
        listOf("apiKey", "appId", "projectId", "senderId").forEach { k ->
            buildConfigField("String", "FCM_${k.uppercase()}", "\"${localProps.getProperty("sincrop.fcm.$k", "")}\"")
        }
    }

    // La chiave di firma resta fuori dal progetto: il percorso del suo file sta in local.properties.
    val signingProps = localProps.getProperty("sincrop.signing")?.let { path ->
        Properties().apply { file(path).takeIf { it.exists() }?.inputStream()?.use { load(it) } }
    }
    signingConfigs {
        if (signingProps?.getProperty("storeFile") != null) {
            create("release") {
                storeFile = file(signingProps.getProperty("storeFile"))
                storePassword = signingProps.getProperty("storePassword")
                keyAlias = signingProps.getProperty("keyAlias")
                keyPassword = signingProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release")
        }
    }
    packaging {
        resources.excludes += setOf("/META-INF/{AL2.0,LGPL2.1}", "DebugProbesKt.bin", "kotlin-tooling-metadata.json")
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

// L'indirizzo del server non sta nel codice: il permesso di collegarsi senza HTTPS
// viene generato al momento della compilazione a partire da sincrop.url in local.properties.
val sincropHost: String = runCatching {
    URI(localProps.getProperty("sincrop.url", "")).host
}.getOrNull() ?: "localhost"
val generatedRes = layout.buildDirectory.dir("generated/sincropRes")
val generateNetworkConfig by tasks.registering {
    val host = sincropHost
    val out = generatedRes
    inputs.property("host", host)
    outputs.dir(out)
    doLast {
        val f = out.get().file("xml/network_security_config.xml").asFile
        f.parentFile.mkdirs()
        f.writeText(
            """
            <?xml version="1.0" encoding="utf-8"?>
            <network-security-config>
                <domain-config cleartextTrafficPermitted="true">
                    <domain includeSubdomains="false">$host</domain>
                </domain-config>
            </network-security-config>
            """.trimIndent()
        )
    }
}
android.sourceSets["main"].res.srcDir(generatedRes)
tasks.named("preBuild") { dependsOn(generateNetworkConfig) }

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.09.03")
    implementation(composeBom)
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-compose:1.9.2")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.6")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation(platform("com.google.firebase:firebase-bom:33.7.0"))
    implementation("com.google.firebase:firebase-messaging")
    // Firebase porta una versione vecchia di Fragment che rompe le richieste di permesso
    implementation("androidx.fragment:fragment-ktx:1.8.5")
}
