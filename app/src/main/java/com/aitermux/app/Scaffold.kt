package com.aitermux

/**
 * Project scaffolds — ready-made starter files for the kinds asked for most often.
 * Pure (no Android): [scaffoldProject] returns relative path → content, and [scaffoldTool] writes
 * them into Termux through the same confirmed write path as write_file.
 */
data class ScaffoldProject(val kind: String, val root: String, val files: Map<String, String>)

val SCAFFOLD_KINDS: List<String> = listOf("html", "python", "node", "android")

/** Lower-cases a project name and accepts only safe characters (no slashes, no leading dot). */
fun scaffoldSafeName(name: String): String? {
    val n = name.trim().replace(' ', '-').lowercase()
    return n.takeIf { it.isNotEmpty() && it.length <= 40 && Regex("^[a-z0-9][a-z0-9._-]*$").matches(it) }
}

/** The scaffold for [kind] named [name], rooted at ~/proj/<name>; null for an unknown kind or an unsafe name. */
fun scaffoldProject(kind: String, name: String): ScaffoldProject? {
    val k = kind.trim().lowercase()
    val n = scaffoldSafeName(name) ?: return null
    val root = "~/proj/" + n
    val files: Map<String, String> = when (k) {
        "html" -> mapOf(
            "index.html" to htmlPage(n),
            "README.md" to "# " + n + "\n\nصفحة ويب مستقلة بملف واحد (HTML + CSS + JS مدمجة، بلا أي ملف خارجي).\n\n## التشغيل\nافتح index.html في المتصفح، أو من الطرفية:\n\n    python3 -m http.server 8000\n"
        )
        "python" -> mapOf(
            "main.py" to pythonMain(n),
            "requirements.txt" to "# اعتماديات المشروع — سطر لكل حزمة، مثال:\n# requests==2.32.3\n",
            "README.md" to "# " + n + "\n\nسكربت بايثون جاهز مع argparse.\n\n## التشغيل\n    python3 main.py --help\n"
        )
        "node" -> mapOf(
            "package.json" to nodePackage(n),
            "index.js" to nodeIndex(n),
            "README.md" to "# " + n + "\n\nمشروع Node.js جاهز.\n\n## التشغيل\n    npm start\n"
        )
        "android" -> mapOf(
            "settings.gradle.kts" to androidSettings(n),
            "build.gradle.kts" to androidRootBuild(),
            "app/build.gradle.kts" to androidAppBuild(),
            "app/src/main/AndroidManifest.xml" to androidManifest(n),
            "app/src/main/java/com/example/app/MainActivity.kt" to androidMainActivity(n),
            "README.md" to "# " + n + "\n\nهيكل تطبيق أندرويد (Jetpack Compose) — AGP 8.5.2 وKotlin 2.0.20.\n\n## البناء\n    gradle assembleDebug\n"
        )
        else -> return null
    }
    return ScaffoldProject(k, root, files)
}

private fun htmlPage(n: String): String = """
<!doctype html>
<html lang="ar" dir="rtl">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>$n</title>
<style>
  :root { color-scheme: light dark; --accent: #2563eb; }
  * { box-sizing: border-box; }
  body { margin: 0; font-family: system-ui, sans-serif; display: grid; place-items: center; min-height: 100vh; }
  main { width: min(560px, 92vw); }
  input, button { font: inherit; padding: .6rem .8rem; border-radius: .6rem; border: 1px solid #8888; }
  button { background: var(--accent); color: #fff; border: 0; cursor: pointer; }
  #out { margin-top: 1rem; white-space: pre-wrap; }
</style>
</head>
<body>
<main>
  <h1>$n</h1>
  <p>اكتب شيئاً ثم اضغط الزر.</p>
  <input id="in" placeholder="نص…">
  <button id="go">تشغيل</button>
  <div id="out"></div>
</main>
<script>
  const out = document.getElementById('out');
  document.getElementById('go').onclick = () => {
    const v = document.getElementById('in').value.trim();
    out.textContent = v ? 'كتبتَ: ' + v : 'اكتب نصاً أولاً';
  };
</script>
</body>
</html>
""".trimStart()

private fun pythonMain(n: String): String = """
#!/usr/bin/env python3
\"\"\"$n — مشروع بايثون جاهز.\"\"\"
import argparse


def greet(name: str) -> str:
    return f"مرحباً {name}"


def main() -> int:
    ap = argparse.ArgumentParser(description="$n")
    ap.add_argument("name", nargs="?", default="العالم", help="الاسم")
    args = ap.parse_args()
    print(greet(args.name))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
""".trimStart()

private fun nodePackage(n: String): String = """
{
  "name": "$n",
  "version": "1.0.0",
  "type": "module",
  "private": true,
  "scripts": { "start": "node index.js" }
}
""".trimStart()

private fun nodeIndex(n: String): String = """
// $n — نقطة البداية لمشروع Node.js
console.log("مرحباً من $n");
""".trimStart()

private fun androidSettings(n: String): String = """
pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
    }
}
rootProject.name = "$n"
include(":app")
""".trimStart()

private fun androidRootBuild(): String = """
plugins {
    id("com.android.application") version "8.5.2" apply false
    id("org.jetbrains.kotlin.android") version "2.0.20" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.0.20" apply false
}
""".trimStart()

private fun androidAppBuild(): String = """
plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}
android {
    namespace = "com.example.app"
    compileSdk = 34
    defaultConfig {
        applicationId = "com.example.app"
        minSdk = 26
        targetSdk = 34
        versionCode = 1
        versionName = "1.0"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true }
}
dependencies {
    implementation("androidx.activity:activity-compose:1.9.2")
    implementation(platform("androidx.compose:compose-bom:2024.09.00"))
    implementation("androidx.compose.material3:material3")
}
""".trimStart()

private fun androidManifest(n: String): String = """
<?xml version="1.0" encoding="utf-8"?>
<manifest xmlns:android="http://schemas.android.com/apk/res/android">
    <application android:label="$n" android:theme="@android:style/Theme.Material.Light">
        <activity android:name=".MainActivity" android:exported="true">
            <intent-filter>
                <action android:name="android.intent.action.MAIN" />
                <category android:name="android.intent.category.LAUNCHER" />
            </intent-filter>
        </activity>
    </application>
</manifest>
""".trimStart()

private fun androidMainActivity(n: String): String = """
package com.example.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                Surface { Text("$n") }
            }
        }
    }
}
""".trimStart()

/** Creates the scaffold in Termux; every file goes through the owner-confirmed write_file path. */
suspend fun scaffoldTool(act: MainActivity, kind: String, name: String): String {
    val p = scaffoldProject(kind, name) ?: return "error: scaffold needs kind (" +
        SCAFFOLD_KINDS.joinToString("|") + ") and a safe name (letters, digits, . _ -). got kind='" + kind + "', name='" + name + "'"
    val written = ArrayList<String>()
    val failed = ArrayList<String>()
    for ((rel, body) in p.files) {
        val r = writeFileTool(act, p.root + "/" + rel, body)
        if (r.startsWith("error") || r.startsWith("the owner declined")) failed.add(rel + ": " + r)
        else written.add(p.root + "/" + rel)
    }
    return scaffoldReport(p, written, failed)
}

/** Summary the model receives after a scaffold run (pure, unit-testable). */
fun scaffoldReport(p: ScaffoldProject, written: List<String>, failed: List<String>): String {
    val sb = StringBuilder()
    sb.append("scaffolded ").append(p.kind).append(" at ").append(p.root).append(" (")
        .append(written.size).append("/").append(p.files.size).append(" files)\n")
    for (w in written) sb.append("  + ").append(w).append("\n")
    for (f in failed) sb.append("  ! ").append(f).append("\n")
    sb.append("next: cd ").append(p.root).append("  (README.md has the run/build steps)")
    return sb.toString()
}
