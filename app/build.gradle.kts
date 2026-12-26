import com.android.build.api.instrumentation.*
import org.objectweb.asm.*

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.compose.compiler)
    id("com.google.devtools.ksp") version "2.1.20-2.0.1"
}

val picoEmulator = providers.gradleProperty("picoEmulator").orNull == "true"

ksp { arg("appfunctions:aggregateAppFunctions","true") }

android {
    namespace = "ink.tooru.bicobico"
    compileSdk = 36
    packaging {
        dex { useLegacyPackaging = true }
        jniLibs {
            useLegacyPackaging = true
            // ZipDepth uses the B3110's HTP V81 backend, never the QNN GPU backend.
            excludes += "**/libQnnGpu.so"
            excludes += "**/libQnnDsp*.so"
            for (version in listOf(68, 69, 73, 75, 79, 85)) {
                excludes += "**/libQnnHtpV${version}*.so"
            }
        }
    }

    defaultConfig {
        applicationId = "app.cineperch.player"
        minSdk = 35
        targetSdk = 35
        versionCode = 34
        versionName = "1.4.11"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        ndk {
            abiFilters += if (picoEmulator) "x86_64" else "arm64-v8a"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    kotlinOptions {
        jvmTarget = "11"
    }
    buildFeatures {
        compose = true
    }
}

dependencies {
    // Last AndroidX AppFunctions line targeting API 36 / AGP 8. Runtime support is optional.
    val appFunctions = "1.0.0-alpha08"
    implementation("androidx.appfunctions:appfunctions:$appFunctions")
    implementation("androidx.appfunctions:appfunctions-service:$appFunctions")
    ksp("androidx.appfunctions:appfunctions-compiler:$appFunctions")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.10.0")
    if (picoEmulator) {
        implementation("com.microsoft.onnxruntime:onnxruntime-android:1.30.0")
    } else {
        implementation(files("libs/onnxruntime-zipdepth-1.30.0.aar"))
    }
    implementation("com.qualcomm.qti:onnxruntime-android-qnn:2.9.0") {
        exclude(group = "com.microsoft.onnxruntime", module = "onnxruntime-android")
    }
    implementation("com.qualcomm.qti:qnn-runtime:2.53.0")
    implementation("com.google.zxing:core:3.5.3")
    implementation("androidx.media3:media3-exoplayer:1.6.1")
    implementation("androidx.media3:media3-exoplayer-hls:1.6.1")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("io.coil-kt:coil-compose:2.7.0")
    implementation("io.coil-kt:coil-gif:2.7.0")
    testImplementation("org.json:json:20240303")
    implementation(libs.androidx.core.ktx)
    // CI can compile against a candidate PICO BOM without changing the reproducible default.
    val picoVersion = providers.gradleProperty("picoSpatialVersion").orElse(libs.versions.spatialBom).get()
    implementation(platform("${libs.spatial.bom.get().module}:$picoVersion"))
    implementation(libs.spatial.core)
    implementation(libs.spatial.ui.platform)
    implementation(libs.spatial.ui.foundation)
    implementation(libs.spatial.ui.design)
    implementation(libs.spatial.ui.sense)
    implementation(libs.spatial.ui.tracking)
    debugImplementation(libs.androidx.ui.tooling)
    implementation(libs.androidx.annotation)
    implementation(libs.androidx.appcompat)
    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    debugImplementation(libs.androidx.ui.tooling.preview)
}

configurations.all {
    resolutionStrategy {
        exclude("androidx.compose.ui", "ui")
        exclude("androidx.compose.ui", "ui-graphics")
        exclude("androidx.compose.ui", "ui-text")
        exclude("androidx.compose.foundation", "foundation")
    }
}

// Media3 1.6.1 HevcConfig.parseImpl assumes a nonempty VPS layer list when a
// 3D reference display SEI is present. Single-layer streams may have no entries.
// Branch to the existing null-VPS path and keep stereoMode unset in that case.
abstract class HevcLayerGuard : AsmClassVisitorFactory<InstrumentationParameters.None> {
    override fun isInstrumentable(classData: ClassData) =
        classData.className == "androidx.media3.extractor.HevcConfig"

    override fun createClassVisitor(classContext: ClassContext, nextClassVisitor: ClassVisitor) =
        object : ClassVisitor(Opcodes.ASM9, nextClassVisitor) {
            override fun visitMethod(access: Int, name: String, descriptor: String,
                                     signature: String?, exceptions: Array<out String>?): MethodVisitor {
                val target = super.visitMethod(access, name, descriptor, signature, exceptions)
                if (name != "parseImpl") return target
                return object : MethodVisitor(Opcodes.ASM9, target) {
                    private var skipStereo: Label? = null
                    private var guarded = false

                    override fun visitJumpInsn(opcode: Int, label: Label) {
                        if (opcode == Opcodes.IFNULL) skipStereo = label
                        super.visitJumpInsn(opcode, label)
                    }

                    override fun visitFieldInsn(opcode: Int, owner: String, name: String, descriptor: String) {
                        super.visitFieldInsn(opcode, owner, name, descriptor)
                        if (opcode != Opcodes.GETFIELD || name != "layerInfos" ||
                            owner != "androidx/media3/container/NalUnitUtil\$H265VpsData") return
                        check(!guarded && descriptor == "Lcom/google/common/collect/ImmutableList;")
                        val nonEmpty = Label()
                        // Stack at this point is [leftViewId, layerInfos].
                        mv.visitInsn(Opcodes.DUP)
                        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "com/google/common/collect/ImmutableList",
                            "isEmpty", "()Z", false)
                        mv.visitJumpInsn(Opcodes.IFEQ, nonEmpty)
                        mv.visitInsn(Opcodes.POP2)
                        mv.visitJumpInsn(Opcodes.GOTO, checkNotNull(skipStereo))
                        mv.visitLabel(nonEmpty)
                        guarded = true
                    }

                    override fun visitEnd() {
                        check(guarded) { "Recheck Media3 HevcConfig before applying the layer guard" }
                        super.visitEnd()
                    }
                }
            }
        }
}

androidComponents.onVariants { variant ->
    variant.instrumentation.transformClassesWith(HevcLayerGuard::class.java, InstrumentationScope.ALL) {}
    variant.instrumentation.setAsmFramesComputationMode(FramesComputationMode.COMPUTE_FRAMES_FOR_INSTRUMENTED_METHODS)
}
