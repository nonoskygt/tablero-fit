plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.nonosky.fitdash"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.nonosky.fitdash"
        minSdk = 21
        // 28 a proposito: se instala a mano, no por la tienda. Con 28 el permiso
        // de ubicacion vale tambien al arrancar con el radio, y la copia del
        // registro se escribe en la memoria compartida en cualquier Android.
        //noinspection ExpiredTargetSdkVersion
        targetSdk = 28
        versionCode = 9
        versionName = "1.3.0"
        buildConfigField("String", "OBD_TCP", "\"\"")
    }

    buildTypes {
        debug {
            // El emulador no tiene Bluetooth: la version de pruebas habla por
            // red con tools/elm_falso.py (adb reverse). En release esto va vacio.
            buildConfigField("String", "OBD_TCP", "\"127.0.0.1:35000\"")
        }
        release {
            isMinifyEnabled = false
            // La misma firma de siempre, como la app del Element: sin ella no
            // se podria actualizar encima.
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    buildFeatures { buildConfig = true }

    // Sin comprimir: no gana nada y copiarlo la primera vez es mas rapido.
    androidResources { noCompress += "map" }

    lint { disable += "ExpiredTargetSdkVersion" }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }

    sourceSets {
        getByName("main").java.srcDirs("src/main/kotlin")
        getByName("test").java.srcDirs("src/test/kotlin")
    }

    testOptions { unitTests.isReturnDefaultValues = true }
}

// Sin el mapa el APK compilaria igual y saldria roto: mejor parar aqui.
tasks.named("preBuild") {
    val mapa = file("src/main/assets/guatemala.map")
    doFirst { require(mapa.length() == 135_176_490L) { "Falta $mapa: ver docs/MAPA.md" } }
}

dependencies {
    implementation("org.mapsforge:mapsforge-map-android:0.25.0")
    implementation("org.mapsforge:mapsforge-themes:0.25.0")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.xerial:sqlite-jdbc:3.46.0.0")
}
