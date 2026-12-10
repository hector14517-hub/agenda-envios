plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}
val run = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()
android {
    namespace = "mx.agendaconsulta.envios"
    compileSdk = 34
    defaultConfig {
        applicationId = "mx.agendaconsulta.envios"
        minSdk = 26
        targetSdk = 34
        versionCode = run
        versionName = "1.0.$run"
    }
    signingConfigs {
        create("rel") {
            storeFile = file(System.getenv("KS_FILE") ?: "../ks.jks")
            storePassword = System.getenv("KS_PASS")
            keyAlias = "agenda"
            keyPassword = System.getenv("KS_PASS")
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("rel")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}
dependencies {
    implementation("com.google.android.gms:play-services-auth:21.2.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20231013") // en las pruebas, JSONObject real en vez del de Android
}
