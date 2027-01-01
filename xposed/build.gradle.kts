plugins {
    alias(libs.plugins.android.library)

}

android {
    namespace = "one.yufz.hmspush.xposed"

    defaultConfig {
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        consumerProguardFiles("consumer-rules.pro")
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }
}

dependencies {
    implementation(project(":common"))
    implementation(project(":xposed-kit"))
    implementation(project(":reflect-kit"))
    implementation(libs.hiddenapibypass)

    testImplementation(libs.json)
    testImplementation(libs.junit)
}
