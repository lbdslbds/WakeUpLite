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
    id("com.google.devtools.ksp") version "2.3.16"
}

java {
    toolchain.languageVersion.set(JavaLanguageVersion.of(27))
}

android {
    namespace = "dev.local.wakeuplite"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }
    buildToolsVersion = "37.0.0"
    defaultConfig {
        applicationId = "dev.local.wakeuplite"
        minSdk = 36
        targetSdk = 37
        versionCode = providers.environmentVariable("GITHUB_RUN_NUMBER").orElse("1").get().toInt()
        versionName = "1.1.$versionCode"
    }
    sourceSets.getByName("main") {
        java.srcDir("../src")
        res.srcDir("../res")
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_27
        // AGP's built-in Kotlin compiler inherits this JVM target.
        targetCompatibility = JavaVersion.VERSION_27
    }
}

logger.lifecycle("Yuki D8/R8 ${com.android.tools.r8.Version.getVersionString()}")

dependencies {
    compileOnly("io.github.libxposed:api:102.0.0")
    implementation("com.highcapable.yukihookapi:yukihook-core:1.5.2")
    implementation("com.highcapable.yukihookapi:yukihook-runtime-libxposed:1.5.2")
    ksp("com.highcapable.yukihookapi:yukihook-compiler:1.5.2")
}
