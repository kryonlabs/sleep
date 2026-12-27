plugins {
    id("com.android.application") version "8.13.2"
    id("org.jetbrains.kotlin.android") version "2.3.20"
    id("org.jetbrains.kotlin.plugin.compose") version "2.3.20"
    id("com.google.devtools.ksp") version "2.3.6"
}
android {
    namespace = "xyz.waozi.sleep"
    compileSdk = 36
    defaultConfig {
        applicationId = "xyz.waozi.sleep"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "0.1"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    buildTypes {
        debug { applicationIdSuffix = ".debug" }
        // Non-debuggable development builds update the same installation and retain its data.
        create("smooth") {
            initWith(getByName("release"))
            applicationIdSuffix = ".debug"
            signingConfig = signingConfigs.getByName("debug")
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        }
        create("motoSmooth") {
            initWith(getByName("smooth"))
            applicationIdSuffix = ".moto.debug"
        }
        create("moto") {
            initWith(getByName("debug"))
            applicationIdSuffix = ".moto.debug"
        }
    }
    if (providers.gradleProperty("motoTest").isPresent) testBuildType = "moto"
    sourceSets.getByName("androidTest").assets.srcDir("schemas")
    buildFeatures { compose = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
kotlin { jvmToolchain(21); compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
ksp { arg("room.schemaLocation", "$projectDir/schemas") }
dependencies {
    implementation("androidx.health.connect:connect-client:1.1.0")
    implementation("com.google.android.gms:play-services-location:19.0.0")
    implementation("com.google.zxing:core:3.5.4")
    implementation("com.google.mlkit:face-detection:16.1.7")
    implementation("com.google.guava:guava:31.1-android")
    for (module in listOf("camera-camera2", "camera-lifecycle", "camera-view", "camera-mlkit-vision")) {
        implementation("androidx.camera:$module:1.4.2")
    }
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation(platform("androidx.compose:compose-bom:2025.05.01"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.1")
    implementation("androidx.room:room-runtime:2.7.2")
    ksp("androidx.room:room-compiler:2.7.2")
    implementation("androidx.datastore:datastore-preferences:1.1.7")
    testImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation(platform("androidx.compose:compose-bom:2025.05.01"))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
}
