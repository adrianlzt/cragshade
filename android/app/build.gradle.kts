plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Firma de release: build-release.sh pasa el keystore y la contraseña por variables de entorno.
val keystorePath: String? = System.getenv("CRAGSHADE_KEYSTORE")

android {
    namespace = "com.adrianlzt.cragshade"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.adrianlzt.cragshade"
        // MediaStore.setRequireOriginal y ACCESS_MEDIA_LOCATION existen desde Android 10.
        minSdk = 29
        targetSdk = 35
        versionCode = 5
        versionName = "1.4"
        buildConfigField("String", "BASE_URL", "\"https://cragshade.k8s.adrianlzt.com\"")
    }

    signingConfigs {
        if (keystorePath != null) {
            create("release") {
                storeFile = file(keystorePath)
                storePassword = System.getenv("CRAGSHADE_KEYSTORE_PASSWORD")
                keyAlias = "cragshade"
                keyPassword = System.getenv("CRAGSHADE_KEYSTORE_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (keystorePath != null) signingConfig = signingConfigs.getByName("release")
        }
    }

    buildFeatures {
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}
