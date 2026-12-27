buildscript {
    repositories {
        mavenCentral()
        google()
    }
    dependencies {
        classpath("org.jetbrains.kotlin:kotlin-gradle-plugin:2.5.0")
    }
}

plugins {
    id("com.android.application") version "9.5.3"
    id("com.google.devtools.ksp") version "2.3.12"
}

android {
    namespace = "dev.local.wakeuplite"
    compileSdk = 37
    defaultConfig {
        applicationId = "dev.local.wakeuplite"
        minSdk = 26
        targetSdk = 35
        versionCode = providers.environmentVariable("GITHUB_RUN_NUMBER").orElse("1").get().toInt()
        versionName = "1.1.$versionCode"
    }
    sourceSets.getByName("main") {
        java.srcDir("../src")
        res.srcDir("../res")
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    compileOnly("io.github.libxposed:api:102.0.0")
    implementation("com.highcapable.yukihookapi:yukihook-core:1.5.2")
    implementation("com.highcapable.yukihookapi:yukihook-runtime-libxposed:1.5.2")
    ksp("com.highcapable.yukihookapi:yukihook-compiler:1.5.2")
}
