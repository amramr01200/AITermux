package com.aitermux

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Integration of the "صَقْل" (saql) skill — interactive 3D stores written in C++ and shown live with WebGL 2:
 * https://github.com/Pythonation/saql-3d-stores  (MIT)
 *
 * What the app does with it:
 *  - recipe: install = git clone (or pull) + pkg python/clang + build the bundled lamp example, start = static server :8000
 *  - plugin: SKILL.md is saved as a skill ("/plu saql") so the model follows the C++-only rules and knows the local paths
 */
const val SAQL_REPO = "https://github.com/Pythonation/saql-3d-stores.git"
const val SAQL_URL = "https://github.com/Pythonation/saql-3d-stores"
const val SAQL_HOME = "~/saql-3d-stores"
const val SAQL_DEMO = "~/saql-demo"
const val SAQL_RECIPE_NAME = "صَقْل 3D (SAQL)"
const val SAQL_PORT = 8000

/** Clones or updates the repo, ensures python3 + a C++17 compiler (clang in Termux), then builds the example lamp. */
const val SAQL_INSTALL = "pkg install -y python clang git >/dev/null 2>&1; " +
    "( [ -d ~/saql-3d-stores/.git ] && (cd ~/saql-3d-stores && git pull --ff-only) || git clone --depth 1 " + SAQL_REPO + " ~/saql-3d-stores ); " +
    "rm -rf ~/saql-demo && mkdir -p ~/saql-demo && cp -r ~/saql-3d-stores/skill/. ~/saql-3d-stores/example/. ~/saql-demo/ && " +
    "cd ~/saql-demo && CXX=clang++ python build.py"

const val SAQL_START = "cd ~/saql-demo && (nohup python -m http.server 8000 > ~/saql-serve.log 2>&1 &) && sleep 1 && echo started"

const val SAQL_CHECK = "[ -f ~/saql-demo/generated/scene.js ] && [ -f ~/saql-demo/generated/hero.png ] && command -v clang++ >/dev/null"

const val SAQL_PLUGIN = "saql"

/** Extra context appended to SKILL.md so the model knows where the files live on this phone. */
const val SAQL_CONTEXT = """## سياق التثبيت داخل تطبيق AI+Termux
- المستودع مثبّت في `~/saql-3d-stores` داخل Termux، ونسخة المثال (الأباجورة) مبنية في `~/saql-demo` وتُخدَم على http://127.0.0.1:8000.
- لبناء متجر أو مجسّم جديد: أنشئ مجلداً جديداً، انسخ إليه `~/saql-3d-stores/skill/.` ثم اكتب/عدّل `product.cpp` و`views.json` و`index.html`، ثم شغّل من Termux: `cd ~/المجلد && CXX=clang++ python build.py` وبعدها `python -m http.server 8000`.
- المترجم في Termux هو `clang++` (حزمة clang، معيار C++17). لا تولّد أي صورة بأي مولّد صور: كل الصور تُصيَّر بـ C++ عبر build.py وتُعرض حيّاً بـ WebGL 2 من engine/viewer.js.
- دليل المحرّك والتحقق في `~/saql-3d-stores/skill/README.md` (‏audit.py للتحقق من الأصول، وverify.py فحص متصفح اختياري يحتاج Playwright).

## AI+Termux context
- Repo lives at ~/saql-3d-stores (Termux); the built example is at ~/saql-demo, served on port 8000.
- New store: copy ~/saql-3d-stores/skill/. into a new folder, write product.cpp + views.json, run `CXX=clang++ python build.py`, then `python -m http.server 8000`.
"""

/** Adds the saql recipe once (so it appears in Settings → tool recipes with Install / Start / Check). */
fun ensureSaqlRecipe() {
    if (Store.recipes.any { it.name == SAQL_RECIPE_NAME }) return
    Store.recipes.add(Recipe(uid(), SAQL_RECIPE_NAME, SAQL_INSTALL, SAQL_START, SAQL_PORT, SAQL_CHECK,
        t("متاجر ثلاثية الأبعاد تُكتب بـ C++ وتُعرض حيّاً بـ WebGL 2، بلا أي توليد صور. بعد التثبيت افتح http://127.0.0.1:8000، وفي الدردشة اكتب /plu saql ليتّبع النموذج قواعد المهارة.",
            "3D stores written in C++ and shown live with WebGL 2, with no image generation. After install open http://127.0.0.1:8000, and type /plu saql in chat so the model follows the skill rules.")))
    Store.saveRecipes()
}

/** Installs/updates the saql repo in Termux, builds the example lamp, then registers the plugin ("/plu saql"). */
suspend fun installSaql(act: MainActivity): String {
    Store.bundles[SAQL_PLUGIN] = "run|" + System.currentTimeMillis() + "|"
    Store.saveSetup()
    val cmd = SAQL_INSTALL + " && echo SAQL_OK; cd ~/saql-3d-stores 2>/dev/null && git rev-parse --short HEAD"
    val x = InstallLock.mutex.withLock { Termux.execWait(act, cmd, 2400000) }
    if (x == null) {
        Store.bundles[SAQL_PLUGIN] = "fail|" + System.currentTimeMillis() + "|" + t("لا رد من Termux", "no reply from Termux")
        Store.saveSetup()
        return "✗ " + t("لا رد من Termux", "No reply from Termux")
    }
    val out = x.second
    val ok = out.contains("SAQL_OK")
    val hash = out.lines().lastOrNull { it.trim().matches(Regex("[0-9a-f]{6,12}")) }?.trim() ?: ""
    Store.bundles[SAQL_PLUGIN] = (if (ok) "ok" else "fail") + "|" + System.currentTimeMillis() + "|" +
        (if (ok) hash else out.takeLast(200).replace("|", " ").replace("\n", " "))
    Store.saveSetup()
    ensureSaqlRecipe()
    if (!ok) return "✗ صَقْل: " + t("فشل التثبيت أو البناء", "install or build failed") + "\n" + out.takeLast(240)
    // Save SKILL.md as a plugin so "/plu saql" injects the full instructions + local paths.
    val skill = withContext(Dispatchers.IO) {
        runCatching {
            val (c, b) = Api.callH("GET", "https://raw.githubusercontent.com/Pythonation/saql-3d-stores/main/skill/SKILL.md", emptyMap())
            if (c == 200) b else ""
        }.getOrDefault("")
    }
    val note = if (skill.isNotBlank()) {
        savePlugin(Plug(SAQL_PLUGIN, "1.0", skill.trim() + "\n\n" + SAQL_CONTEXT, "saql-3d"))
        t(" وأُضيفت المهارة: /plu saql", " and the skill was added: /plu saql")
    } else t(" (تعذّر جلب SKILL.md الآن؛ أعد المحاولة أو استورده من تبويب الإضافات)", " (could not fetch SKILL.md now; retry or import it from the plugins tab)")
    return "✓ صَقْل" + (if (hash.isNotBlank()) " ($hash)" else "") + note +
        "\n" + t("افتح المتجر التجريبي: http://127.0.0.1:8000 (زر التشغيل في الوصفات)", "Open the demo store: http://127.0.0.1:8000 (Start in recipes)")
}

/** Settings card for saql: status, install/update, open the local demo, repo page. */
@Composable fun SaqlCard(act: MainActivity, setDiag: (String) -> Unit) {
    val st = Store.bundles[SAQL_PLUGIN]?.split('|', limit = 3)
    G("صَقْل · " + t("متاجر ثلاثية الأبعاد بالكود وحده", "3D stores from code alone"), 17, true, Gold, Modifier.padding(top = 16.dp))
    G(t("مهارة من Pythonation: كل مجسّم وصورة تُكتب بـ C++ (product.cpp) وتُصيَّر عبر build.py، ثم يُعرض المجسّم حيّاً في المتصفح بـ WebGL 2. التطبيق ينسخ المستودع إلى Termux ويبني مثال الأباجورة ويشغّله على المنفذ 8000، ويسجّل المهارة كإضافة «saql».",
        "A skill by Pythonation: every mesh and image is written in C++ (product.cpp) and rendered by build.py, then shown live in the browser with WebGL 2. The app clones the repo into Termux, builds the lamp example on port 8000, and registers the skill as the “saql” plugin."), 12)
    G(when {
        st == null -> t("◌ لم يُثبَّت بعد", "◌ Not installed yet")
        st[0] == "ok" -> t("✓ مثبّت ومبني (", "✓ Installed and built (") + st.getOrElse(2) { "" } + ")" + if (plugins().any { it.name == SAQL_PLUGIN }) t(" · المهارة مسجّلة", " · skill registered") else ""
        st[0] == "run" -> t("⏳ جارٍ التثبيت…", "⏳ Installing…")
        else -> "✗ " + st.getOrElse(2) { "" }
    }, 12, color = Gold)
    Row {
        TextButton({ Store.appScope.launch { setDiag(t("جارٍ تثبيت صقل وبناء المثال… قد يستغرق دقائق", "Installing saql and building the example… may take minutes")); setDiag(installSaql(act)) } }) { Text(t("تثبيت / تحديث وبناء", "Install / update & build"), color = Gold) }
        TextButton({ runCatching { act.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("http://127.0.0.1:$SAQL_PORT"))) } }) { Text(t("فتح المتجر التجريبي", "Open demo store"), color = Gold) }
        TextButton({ runCatching { act.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(SAQL_URL))) } }) { Text(t("المستودع", "Repository"), color = Gold) }
    }
    G(t("بعد التثبيت اكتب في الدردشة: /plu saql متجر أحذية — ليقرأ النموذج المهارة كاملة ويبني متجرك الجديد.", "After installing, type in chat: /plu saql a shoe store — the model reads the whole skill and builds your new store."), 11)
}
