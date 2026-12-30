import com.android.build.api.variant.KotlinMultiplatformAndroidComponentsExtension
import org.gradle.api.file.DirectoryProperty
import com.guyuuan.kmp.mpv.download.NativeArchive
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.Sync
import org.gradle.api.tasks.testing.Test
import org.jetbrains.kotlin.gradle.ExperimentalKotlinGradlePluginApi
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.plugin.KotlinSourceSetTree
import org.jetbrains.kotlin.gradle.plugin.mpp.KotlinNativeTarget
import org.jetbrains.kotlin.gradle.plugin.mpp.NativeBuildType

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidMultiplatformLibrary)
    alias(libs.plugins.mavenPublish)
}

abstract class PrepareAndroidJniLibs : Sync() {
    @get:OutputDirectory
    abstract val outputDirectory: DirectoryProperty

    init {
        into(outputDirectory)
    }
}

val androidNativeTargetNames = setOf("androidNativeArm64", "androidNativeX64")
val androidNativeBridgeDir = layout.projectDirectory.dir("src/androidNativeBridgeMain/cpp")
val androidNativeBridgeHeader = androidNativeBridgeDir.file("mpv_bridge.h").asFile
val androidNativeBridgeSource = androidNativeBridgeDir.file("mpv_jni.cpp").asFile
val androidNdkVersion = "29.0.14206865"
val androidNdkHostTag = when {
    System.getProperty("os.name").startsWith("Mac", ignoreCase = true) -> "darwin-x86_64"
    System.getProperty("os.name").startsWith("Windows", ignoreCase = true) -> "windows-x86_64"
    else -> "linux-x86_64"
}
val androidComponents = extensions.getByType<KotlinMultiplatformAndroidComponentsExtension>()
val androidNdkDirectory = androidComponents.sdkComponents.sdkDirectory.map {
    it.dir("ndk/$androidNdkVersion")
}

fun KotlinNativeTarget.configureAndroidJniBridge() {
    compilations.getByName("main").cinterops.create("mpvBridge") {
        headers(androidNativeBridgeHeader)
        includeDirs(androidNativeBridgeDir)
        packageName("com.guyuuan.kmp.mpv.bridge")
        // Kotlin 2.4 requires indirect calls when C/C++ sources are compiled by cinterop.
        extraOpts(
            "-Xccall-mode",
            "indirect",
            "-Xcompile-source",
            androidNativeBridgeSource.absolutePath,
            "-Xsource-compiler-option",
            "-std=c++17",
            "-Xsource-compiler-option",
            "-fno-exceptions",
            "-Xsource-compiler-option",
            "-fno-rtti",
        )
    }
    binaries.sharedLib(listOf(NativeBuildType.RELEASE)) {
        baseName = "mpvbridge"
        linkerOpts("-ldl", "-landroid", "-llog")
    }
}

val androidArchive = tasks.register<NativeArchive>("downloadMpvAndroid") {
    asset.set("android")
}

// The native loader tests require real host libraries on macOS and Windows.
val hostOs = System.getProperty("os.name").lowercase()
if ("mac" in hostOs || "win" in hostOs) {
    val hostArch = System.getProperty("os.arch").lowercase()
    val platform = when {
        "win" in hostOs -> "windows-x86-64"
        hostArch in setOf("arm64", "aarch64") -> "darwin-aarch64"
        else -> "darwin-x86-64"
    }
    val hostArchive = tasks.register<NativeArchive>("downloadMpvTestHost") {
        asset.set(platform)
    }
    val hostDirectory = layout.buildDirectory.dir("mpvKmp/testHost/$platform")
    val prepareTestHost = tasks.register<Sync>("prepareMpvTestHost") {
        dependsOn(hostArchive)
        from(zipTree(hostArchive.flatMap { it.archive }))
        into(hostDirectory)
    }
    tasks.withType<Test>().matching { it.name == "jvmTest" }.configureEach {
        dependsOn(prepareTestHost)
        inputs.dir(hostDirectory)
        systemProperty("mpv.kmp.native.dir", hostDirectory.get().asFile.absolutePath)
    }
}

mavenPublishing {
    pom {
        licenses {
            license {
                name.set("GNU Lesser General Public License, version 2.1 or later (bundled native libraries)")
                url.set("https://www.gnu.org/licenses/old-licenses/lgpl-2.1.html")
                distribution.set("repo")
            }
            license {
                name.set("GNU Lesser General Public License, version 3 or later (bundled native libraries)")
                url.set("https://www.gnu.org/licenses/lgpl-3.0.html")
                distribution.set("repo")
            }
        }
    }
}

kotlin {
    android {
        namespace = "com.guyuuan.kmp.mpv.shared"
        compileSdk = libs.versions.android.compileSdk.get().toInt()
        minSdk = libs.versions.android.minSdk.get().toInt()
        withHostTest {}
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_11)
        }
        optimization {
            consumerKeepRules.file("consumer-rules.pro")
        }

    }
    val androidNativeArm64Target = androidNativeArm64().apply {
        configureAndroidJniBridge()
    }
    val androidNativeX64Target = androidNativeX64().apply {
        configureAndroidJniBridge()
    }

    @OptIn(ExperimentalKotlinGradlePluginApi::class)
    applyHierarchyTemplate {
        withSourceSetTree(KotlinSourceSetTree.main, KotlinSourceSetTree.test)
        common {
            withCompilations { compilation ->
                compilation.target.name !in androidNativeTargetNames
            }
            group("native") {
                group("apple") {
                    group("ios") {
                        withIos()
                    }
                }
            }
        }
        group("androidNativeBridge") {
            withAndroidNative()
        }
    }

    listOf(
        iosArm64(),
        iosSimulatorArm64()
    ).forEach { iosTarget ->
        iosTarget.binaries.framework {
            baseName = "Shared"
            isStatic = true
            binaryOption("bundleId", "com.guyuuan.mpv.kmp.mpv")
        }
        iosTarget.compilations.getByName("main").cinterops.create("mpv") {
            defFile("src/nativeInterop/cinterop/mpv.def")
            includeDirs(project.file("libs/include"))
        }
    }
    
    jvm()
    
    sourceSets {
        commonMain.dependencies {
            implementation(libs.kermit)
            implementation(libs.kotlinx.coroutines.core)
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
        }
        jvmMain {
            resources.exclude("darwin-*/**", "linux-*/**", "windows-*/**")
            dependencies {
                implementation(libs.jna)
                implementation(libs.jogl.all.main)
                implementation(libs.gluegen.rt.main)
            }
        }
    }

    val prepareAndroidJniLibs by tasks.registering(PrepareAndroidJniLibs::class) {
        group = "build"
        description = "Collects Kotlin/Native JNI bridges and the Android C++ runtime for the AAR."
        outputDirectory.set(layout.buildDirectory.dir("generated/androidMain/jniLibs"))

        dependsOn(androidArchive)
        from(zipTree(androidArchive.flatMap { it.archive })) {
            include("arm64-v8a/*.so", "x86_64/*.so")
        }

        val arm64Bridge = androidNativeArm64Target.binaries.getSharedLib(NativeBuildType.RELEASE)
        val x64Bridge = androidNativeX64Target.binaries.getSharedLib(NativeBuildType.RELEASE)
        dependsOn(arm64Bridge.linkTaskProvider, x64Bridge.linkTaskProvider)
        from(arm64Bridge.outputFile) {
            into("arm64-v8a")
        }
        from(x64Bridge.outputFile) {
            into("x86_64")
        }

        val ndkSysroot = androidNdkDirectory.map {
            it.dir("toolchains/llvm/prebuilt/$androidNdkHostTag/sysroot/usr/lib")
        }
        from(ndkSysroot.map { it.file("aarch64-linux-android/libc++_shared.so") }) {
            into("arm64-v8a")
        }
        from(ndkSysroot.map { it.file("x86_64-linux-android/libc++_shared.so") }) {
            into("x86_64")
        }
    }

    androidComponents.onVariants { variant ->
        variant.sources.jniLibs?.addGeneratedSourceDirectory(prepareAndroidJniLibs) {
            it.outputDirectory
        }
    }
}
