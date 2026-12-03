plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.hongtian.seefox"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.hongtian.seefox"
        minSdk = 24
        targetSdk = 34
        versionCode = 1
        versionName = "1.0"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    // 两个环境各出一个包：一次编译同时产出 dev（测试站）/ prod（正式站）两个 APK
    flavorDimensions += "env"
    productFlavors {
        create("dev") {
            dimension = "env"
            applicationIdSuffix = ".dev"
            versionNameSuffix = "-dev"
            buildConfigField("String", "BUILD_ENV", "\"dev\"")
            manifestPlaceholders["appName"] = "极安·测试"
            resValue("string", "env_label", "测试环境")
        }
        create("prod") {
            dimension = "env"
            buildConfigField("String", "BUILD_ENV", "\"prod\"")
            manifestPlaceholders["appName"] = "极安"
            resValue("string", "env_label", "正式环境")
        }
    }

    buildFeatures {
        // EnvConfig 用 BuildConfig.BUILD_ENV 区分测试/正式环境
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

dependencies {
    implementation("androidx.core:core-ktx:1.12.0")
    implementation("androidx.appcompat:appcompat:1.6.1")
    implementation("com.google.android.material:material:1.11.0")
    implementation("androidx.constraintlayout:constraintlayout:2.1.4")
    implementation("androidx.fragment:fragment-ktx:1.6.2")
    implementation("com.github.bumptech.glide:glide:4.16.0")
    implementation("androidx.viewpager2:viewpager2:1.0.0")
    implementation("androidx.swiperefreshlayout:swiperefreshlayout:1.1.0")
    implementation("androidx.recyclerview:recyclerview:1.3.2")
    implementation("androidx.work:work-runtime-ktx:2.9.1")
}
