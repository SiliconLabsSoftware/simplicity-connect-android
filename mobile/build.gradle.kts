import org.gradle.api.tasks.Copy

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.parcelize")
    id("org.jetbrains.kotlin.kapt")
    id("com.google.dagger.hilt.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("dev.detekt")
}

repositories {
    maven { url = uri("https://maven.fabric.io/public") }
    maven { url = uri("https://jitpack.io") }
    mavenCentral()
}

// Registered Copy task (not assemble.doLast { copy { } }) keeps configuration cache working:
// doLast + copy { } resolves to project.copy() at execution time and captures Project.
tasks.register<Copy>("copySiConnectReleaseApkToBuilds") {
    from(layout.buildDirectory.dir("outputs/apk/Si-Connect/release")) {
        include("*.apk")
        // Stable name for scripts (e.g. automation_scripts/launch_apk.sh)
        rename { _ -> "mobile-Si-Connect-release.apk" }
    }
    into(layout.projectDirectory.dir("Builds"))
}

android {
    compileSdk = 36
    namespace = "com.siliconlabs.bledemo"

    defaultConfig {
        minSdk = 30
        targetSdk = 36

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        externalNativeBuild {
            cmake {
                arguments += listOf("-DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZE=0N")
            }
        }
    }

    packaging {
        resources {
            excludes += listOf(
                "META-INF/INDEX.LIST",
                "META-INF/io.netty.versions.properties",
                "META-INF/versions/**",
                "META-INF/*.SF",
                "META-INF/*.DSA",
                "META-INF/*.RSA",
            )
            pickFirsts += listOf("META-INF/versions/9/OSGI-INF/MANIFEST.MF")
        }
        jniLibs { useLegacyPackaging = true }
    }



    buildTypes {
        release {
            // R8 (AGP default shrinker): code shrinking + obfuscation + optimization.
            // Resource shrinking left off until minify is validated on release smoke tests.
            isMinifyEnabled = true
            isShrinkResources = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            signingConfig = signingConfigs.getByName("debug")

            ndk {
                abiFilters.add("armeabi-v7a")
                abiFilters.add("arm64-v8a")
                abiFilters.add("x86_64")
                abiFilters.add("x86")
            }
        }
        debug {
            isDebuggable = true
        }
    }



    lint {
        checkReleaseBuilds = false
        // Or, if you prefer, you can continue to check for errors in release builds,
        // but continue the build even when errors are found:
        abortOnError = false
        baseline = file("lint-baseline.xml")
    }

    val versionDim = "version"
    flavorDimensions.add(versionDim)

    productFlavors {
        create("Si-Connect") {
            dimension = versionDim
            applicationId = "com.siliconlabs.bledemo"
            versionCode = 87
            versionName = "3.4.0"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = JavaVersion.VERSION_17.toString()
    }

    kapt {
        correctErrorTypes = true
        arguments {
            arg("room.schemaLocation", "$projectDir/schemas")
        }
    }

    sourceSets {
        getByName("main") {
            jniLibs.srcDir("libs")
        }
    }

    buildFeatures {
        viewBinding = true
        buildConfig = true
        compose = true
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
        unitTests.isIncludeAndroidResources = true
    }

    applicationVariants.all {
        outputs.all {
            val apkName = "mobile-${name}-${versionName}.apk"
            (this as? com.android.build.gradle.internal.api.BaseVariantOutputImpl)?.outputFileName = apkName
        }
        if (buildType.name == "release") {
            assembleProvider.configure {
                finalizedBy(tasks.named("copySiConnectReleaseApkToBuilds"))
            }
        }
    }

}

detekt {
    buildUponDefaultConfig = true
    // Current findings. Later runs report only issues that are not in this file.
    baseline.set(layout.projectDirectory.file("config/detekt/baseline.xml"))
    // Package directories use underscores (gatt_configurator, iop_test, ...).
    config.from(files("config/detekt/detekt.yml"))
    // Optional extra overlay, for example a one-off rule change in CI.
    providers.gradleProperty("analysis.detektConfig").orNull?.let { config.from(it) }
}

tasks.withType<dev.detekt.gradle.Detekt>().configureEach {
    jvmTarget.set("17")
    val changedFiles = providers.gradleProperty("analysis.changedFiles")
    if (changedFiles.orNull?.isNotBlank() == true) {
        val selected = changedFiles.get().split(',')
            .map { it.trim().removePrefix("mobile/") }
            .filter { it.isNotEmpty() }
            .map { project.file(it) }
            .filter { it.isFile && it.extension == "kt" }
        setSource(selected)
    } else {
        // The plain detekt task does not include Android instrumented tests.
        // CI can still pass those files, so the baseline has to cover them too.
        source(
            fileTree("src/androidTest") {
                include("**/*.kt", "**/*.kts")
            }
        )
    }
    reports {
        html.required.set(true)
        checkstyle.required.set(true)
        sarif.required.set(false)
        markdown.required.set(false)
    }
}

java {
    sourceCompatibility = JavaVersion.VERSION_11
    targetCompatibility = JavaVersion.VERSION_11
}
dependencies {
    // Exclude local gdx jars so we rely on maven artifacts with natives
    implementation(fileTree("libs") {
        include("*.jar", "*.so")
        exclude("gdx*.jar", "gdx-backend-android*.jar")
    })

    // LibGDX updated to 1.13.5
    val gdxVersion = "1.14.2"
    implementation("com.badlogicgames.gdx:gdx:$gdxVersion")
    implementation("com.badlogicgames.gdx:gdx-backend-android:$gdxVersion")
    implementation("com.badlogicgames.gdx:gdx-platform:$gdxVersion:natives-armeabi-v7a")
    implementation("com.badlogicgames.gdx:gdx-platform:$gdxVersion:natives-arm64-v8a")
    implementation("com.badlogicgames.gdx:gdx-platform:$gdxVersion:natives-x86")
    implementation("com.badlogicgames.gdx:gdx-platform:$gdxVersion:natives-x86_64")

    // This dependency is downloaded from the Google’s Maven repository.
    // Make sure you also include that repository in your project's build.gradle file.
    val googlePlayVersion = "2.1.0"
    implementation("com.google.android.play:feature-delivery:$googlePlayVersion")
    implementation("com.google.android.play:review:2.0.2")
    implementation("com.google.android.play:app-update:$googlePlayVersion")


    // For Kotlin users, also import the Kotlin extensions library for Play Feature Delivery:
    implementation("com.google.android.play:feature-delivery-ktx:$googlePlayVersion")
//    implementation("com.google.android.play:review-ktx:2.0.2")
    implementation("com.google.android.play:app-update-ktx:$googlePlayVersion")
    // androidx
    implementation("androidx.core:core-ktx:1.17.0")
    implementation("androidx.appcompat:appcompat:1.7.1")
    implementation("androidx.fragment:fragment:1.8.9")
    implementation("androidx.core:core-splashscreen:1.0.1")
    val lifecycleVersion = "2.9.3"
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:$lifecycleVersion")
    implementation("androidx.activity:activity-ktx:1.10.1")
    implementation("com.google.android.material:material:1.12.0")

    // Coroutines
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.11.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")

    // UI components
    implementation("androidx.datastore:datastore-preferences:1.1.7")
    implementation("androidx.lifecycle:lifecycle-livedata-ktx:$lifecycleVersion")
    implementation("androidx.cardview:cardview:1.0.0")
    implementation("androidx.recyclerview:recyclerview:1.4.0")
    implementation("androidx.gridlayout:gridlayout:1.0.0")
    implementation("androidx.constraintlayout:constraintlayout:2.2.1")
    implementation("androidx.swiperefreshlayout:swiperefreshlayout:1.1.0")

    implementation("io.github.g00fy2.quickie:quickie-bundled:1.11.0")

    implementation("com.google.android.flexbox:flexbox:3.0.0")
    //MPAndroidChart is added as jar library file
    //implementation("com.github.PhilJay:MPAndroidChart:v3.0.3")

    // Navigation
    implementation("androidx.navigation:navigation-fragment-ktx:$lifecycleVersion")
    implementation("androidx.navigation:navigation-ui-ktx:$lifecycleVersion")
    implementation("androidx.navigation:navigation-dynamic-features-fragment:$lifecycleVersion")

    // Dependency injection
    val daggerVersion ="2.57.1"
    implementation("com.google.dagger:hilt-android:$daggerVersion")
    kapt("com.google.dagger:hilt-android-compiler:$daggerVersion")
    implementation("com.google.dagger:hilt-android:$daggerVersion")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.material3:material3")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
    kapt("com.google.dagger:hilt-android-compiler:$daggerVersion")

    // View binding
    implementation("com.github.kirich1409:viewbindingpropertydelegate-noreflection:1.5.9")

    // Logging
    implementation("com.jakewharton.timber:timber:5.0.1")

    // Parsing
    implementation("com.google.code.gson:gson:2.14.0")
    implementation("com.opencsv:opencsv:5.12.0")
    implementation("androidx.activity:activity:1.13.0")

    // Only used for Int.pow() method in a couple of places
    implementation("com.google.guava:guava:33.7.1-android")

    // Coil
    val coilVersion = "2.7.0"
    implementation("io.coil-kt:coil:$coilVersion")
    implementation("io.coil-kt:coil-gif:$coilVersion")
    implementation("io.coil-kt:coil-svg:$coilVersion")

    // JVM unit tests run on the host with mocks. They do not need a device.
    testImplementation("junit:junit:4.13.2")
    testImplementation("io.mockk:mockk:1.13.16")
    testImplementation("net.sf.kxml:kxml2:2.3.0")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.10.2")
    testImplementation("androidx.arch.core:core-testing:2.2.0")

    // instrumented tests
    androidTestUtil("androidx.test:orchestrator:1.6.1")
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("androidx.test:rules:1.7.0")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")

    //Matter
    val cameraVersion = "1.4.1"
    implementation("androidx.camera:camera-core:$cameraVersion")
    implementation("androidx.camera:camera-camera2:$cameraVersion")
    implementation("androidx.camera:camera-lifecycle:$cameraVersion")
    implementation("androidx.camera:camera-view:$cameraVersion")
    implementation("com.google.mlkit:barcode-scanning:17.3.0")

    //DevKitSensor917 Demo
    val retrofitVersion = "3.0.0"
    implementation("com.squareup.retrofit2:retrofit:$retrofitVersion")
    implementation("com.squareup.retrofit2:converter-gson:$retrofitVersion")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:$lifecycleVersion")

    // Room (Activity Log archives)
    val roomVersion = "2.8.4"
    implementation("androidx.room:room-runtime:$roomVersion")
    implementation("androidx.room:room-ktx:$roomVersion")
    implementation("androidx.room:room-paging:$roomVersion")
    kapt("androidx.room:room-compiler:$roomVersion")
    implementation("androidx.paging:paging-runtime-ktx:3.3.6")
    androidTestImplementation("androidx.room:room-testing:$roomVersion")

    // CBAP+ certificate / ECDH / AES-CCM (BouncyCastle)
    implementation("org.bouncycastle:bcpkix-jdk18on:1.83")
    implementation("org.bouncycastle:bcprov-jdk18on:1.83")

    implementation ("com.daimajia.swipelayout:library:1.2.0@aar")
    //Material Design
    //implementation("com.google.android.material:material:1.12.0")

    implementation ("org.eclipse.paho:org.eclipse.paho.client.mqttv3:1.2.5")
    implementation ("io.github.mayzs:paho.mqtt.android:1.2.7")
    implementation("androidx.work:work-runtime:2.11.2")
    implementation("androidx.work:work-runtime-ktx:2.11.2")


    //Channel Sounding
    implementation("com.github.skydoves:balloon:1.7.6")

    //JetPack compose
    val composeBom = platform("androidx.compose:compose-bom:2024.06.00")
    implementation(composeBom)
    androidTestImplementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material:material")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.activity:activity-compose")
    // Material 3
    implementation("androidx.compose.material3:material3")
    // Optional – Material Icons (if you need them)
    implementation("androidx.compose.material:material-icons-extended")
    // Lifecycle integration
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:$lifecycleVersion")
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-tooling")

    implementation("com.pranavpandey.android:dynamic-toasts:4.3.0")

    implementation(
        "org.jetbrains.kotlinx:kotlinx-serialization-core:1.8.1"
    )

}
