plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "one.yufz.xposedkit"

    defaultConfig {
        consumerProguardFiles("consumer-rules.pro")
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

dependencies {
    compileOnly(libs.xposed.api)
    compileOnly(libs.libxposed.api)

    testImplementation(libs.junit)
}
