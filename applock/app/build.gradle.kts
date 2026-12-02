import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// GitHub Actions에서 빌드할 때마다 버전 번호가 올라가요
val buildNumber = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()

android {
    namespace = "com.amuguna.applock"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.amuguna.applock"
        minSdk = 26
        targetSdk = 35
        versionCode = buildNumber
        versionName = "1.0.$buildNumber"
    }

    // 모든 빌드를 같은 키로 서명해야 새 버전을 기존 앱 위에 덮어 설치할 수 있어요.
    // 개인용 앱이라 키를 저장소에 함께 넣어 뒀어요 (공개 저장소라 비밀은 아니에요).
    signingConfigs {
        create("shared") {
            storeFile = file("signing/lock.keystore")
            storeType = "PKCS12"
            storePassword = "lockapp"
            keyAlias = "lock"
            keyPassword = "lockapp"
        }
    }

    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("shared")
        }
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("shared")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}
