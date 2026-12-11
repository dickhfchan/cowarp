plugins {
    id("com.android.application")
}

android {
    namespace = "dev.cowarp"
    compileSdk = 37
    ndkVersion = "30.0.16248370"

    defaultConfig {
        applicationId = "dev.cowarp"
        minSdk = 24
        targetSdk = 35
        versionCode = 1
        versionName = "0.1"
        ndk { abiFilters += listOf("armeabi-v7a", "arm64-v8a") }
    }

    buildTypes {
        release {
            // The Go library is called through JNI by name: no shrinking.
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    // Compressed in the APK, unpacked at install: a smaller file to sideload.
    packaging { jniLibs { useLegacyPackaging = true } }
}

// The tunnel: ../tunnel (Go, with usque) built by gomobile into libs/tunnel.aar.
// Needs go on the PATH; gomobile and gobind are pinned as tools in tunnel/go.mod.
val goBind = tasks.register<Exec>("goBind") {
    val tunnel = rootProject.layout.projectDirectory.dir("tunnel")
    val sdkDir = androidComponents.sdkComponents.sdkDirectory
    val ndkDir = androidComponents.sdkComponents.ndkDirectory
    inputs.files(fileTree(tunnel) { include("**/*.go", "go.mod", "go.sum") })
    outputs.file(layout.projectDirectory.file("libs/tunnel.aar"))
    workingDir = tunnel.asFile
    doFirst {
        val exec = this as Exec
        exec.environment("ANDROID_HOME", sdkDir.get().asFile.absolutePath)
        exec.environment("ANDROID_NDK_HOME", ndkDir.get().asFile.absolutePath)
    }
    commandLine(
        "go", "tool", "gomobile", "bind",
        "-target=android/arm,android/arm64", "-androidapi", "24",
        "-javapkg", "dev.cowarp", "-trimpath", "-ldflags=-s -w",
        "-o", layout.projectDirectory.file("libs/tunnel.aar").asFile.absolutePath, ".",
    )
}
tasks.named("preBuild") { dependsOn(goBind) }

dependencies {
    implementation(files("libs/tunnel.aar"))
    testImplementation("junit:junit:4.13.2")
}
