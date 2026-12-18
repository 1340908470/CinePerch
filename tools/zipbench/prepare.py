"""Build a separate, non-debuggable instrumentation APK from production depth sources."""
from pathlib import Path
import shutil
root = Path('.local/zip-matrix')
java = root/'src/main/java'
java.mkdir(parents=True,exist_ok=True)
assets = root/'src/main/assets'
assets.mkdir(exist_ok=True)
shutil.copy('app/src/main/assets/zipdepth.onnx',assets)
shutil.copy('app/src/main/assets/zipdepth-LICENSE.txt',assets)
for file in Path('.local/npu-hi/src/main/assets').glob('*'):
    if file.suffix in ('.png','.jpg'): shutil.copy(file,assets)
for name in ['DepthEstimator','DepthProfile','DepthStabilizer','DepthComparison','DepthReadback','DepthRuntime']:
    f=Path('app/src/main/java/ink/tooru/bicobico/player')/(name+'.kt')
    code=f.read_text(encoding='utf8')
    if name=='DepthRuntime':
        code=code.replace('"htp_performance_mode" to profile.power.option','"htp_performance_mode" to Bench.mode')
        assert 'to Bench.mode' in code and 'session.disable_cpu_ep_fallback' in code
    if name=='DepthEstimator':
        code=code.replace('private val values =','val values =').replace('session.run(feeds)', 'val t0=System.nanoTime()\n        session.run(feeds)').replace('normalizeDepth(values,normalized','Bench.inferNs=System.nanoTime()-t0\n        normalizeDepth(values,normalized')
    (java/f.name).write_text(code,encoding='utf8')
shutil.copy('tools/zipbench/Bench.kt',java)
(root/'settings.gradle').write_text("pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }\ndependencyResolutionManagement { repositories { google(); mavenCentral() } }\nrootProject.name='ZipMatrix'")
(root/'gradle.properties').write_text("android.useAndroidX=true\norg.gradle.jvmargs=-Xmx2048m")
(root/'build.gradle').write_text("""plugins {
 id 'com.android.application' version '8.13.2'
 id 'org.jetbrains.kotlin.android' version '2.1.20'
}
android {
 namespace 'lab.zipmatrix'
 compileSdk 35
 defaultConfig {
    applicationId 'lab.zipmatrix'
    minSdk 35
    targetSdk 35
    ndk { abiFilters 'arm64-v8a' }
 }
 compileOptions { sourceCompatibility JavaVersion.VERSION_11; targetCompatibility JavaVersion.VERSION_11 }
 kotlinOptions { jvmTarget='11' }
 buildTypes { debug { debuggable false } }
 packaging { jniLibs { useLegacyPackaging true; keepDebugSymbols += '**/*.so' } }
}
dependencies {
 implementation files('../../app/libs/onnxruntime-zipdepth-1.30.0.aar')
 implementation('com.qualcomm.qti:onnxruntime-android-qnn:2.9.0') { exclude group: 'com.microsoft.onnxruntime', module: 'onnxruntime-android' }
 implementation 'com.qualcomm.qti:qnn-runtime:2.53.0'
}
""")
(root/'src/main/AndroidManifest.xml').write_text("""<manifest xmlns:android="http://schemas.android.com/apk/res/android" xmlns:tools="http://schemas.android.com/tools">
<uses-permission android:name="android.permission.INTERNET" tools:node="remove"/>
<application android:label="ZipDepth Matrix" android:allowBackup="false">
<provider android:name="ai.onnxruntime.TelemetryInitializer" tools:node="remove"/>
<uses-native-library android:name="libcdsprpc.so" android:required="false"/>
<uses-native-library android:name="libadsprpc.so" android:required="false"/>
</application>
<instrumentation android:name="ink.tooru.bicobico.player.Bench" android:targetPackage="lab.zipmatrix"/>
</manifest>""")
