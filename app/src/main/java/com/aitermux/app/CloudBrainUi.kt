package com.aitermux

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/** كل أزرار الذكاء السحابي الجديدة، تُعرض داخل كرت الدماغ السحابي الموجود. */
@Composable fun CloudBrainCards(act: MainActivity, setDiag: (String) -> Unit) {
    var kg by remember { mutableStateOf("") }
    var ds by remember { mutableStateOf(Kaggle.dataset()) }
    var goal by remember { mutableStateOf("") }
    var web by remember { mutableStateOf("") }

    G(t("الذكاء السحابي الحقيقي (كل المساحات مربوطة)", "The real cloud brain (all spaces linked)"), 17, true, Gold, Modifier.padding(top = 16.dp))
    G(t("الترتيب الصحيح: سحب ودمج من كل مساحة أولاً، ثم رفع النسخة الموحدة — فلا تُفقد معرفة أبداً. المساحات: jsonblob وSupabase وGitHub خاص وKaggle.",
        "Correct order: pull and merge from every space first, then push the merged copy — knowledge is never lost. Spaces: jsonblob, Supabase, a private GitHub repo and Kaggle."), 12)
    G(CloudMesh.status(), 11)
    Row {
        TextButton({ Store.appScope.launch { setDiag(t("جارٍ المزامنة الكاملة…", "Full sync…")); setDiag(CloudMesh.sync()) } }) { Text(t("مزامنة الكل", "Sync all"), color = Gold) }
        TextButton({ Store.appScope.launch { setDiag(CloudMesh.pullAll()) } }) { Text(t("سحب ودمج", "Pull & merge"), color = Gold) }
        TextButton({ Store.appScope.launch { setDiag(CloudMesh.pushAll()) } }) { Text(t("رفع", "Push"), color = Gold) }
    }

    G(t("Kaggle (مساحة دماغ مجانية)", "Kaggle (free brain space)"), 17, true, Gold, Modifier.padding(top = 16.dp))
    G(t("من kaggle.com ← Account ← Create New API Token، الصق محتوى kaggle.json هنا: يُحفظ الدماغ في مجموعة بيانات تملكها، وتُسحب وتُدمج عند الطلب.",
        "From kaggle.com → Account → Create New API Token, paste the kaggle.json content here: the brain is kept in a dataset you own, pulled and merged on demand."), 12)
    F(t("محتوى kaggle.json", "kaggle.json content"), kg) { kg = it }
    F(t("اسم مجموعة البيانات", "dataset name"), ds) { ds = it; Store.tokens["kg_dataset"] = it; Store.save() }
    Row {
        GBtn(t("حفظ بيانات الاعتماد", "Save credentials")) { setDiag(Kaggle.saveJson(kg)) }
        TextButton({ Store.appScope.launch { setDiag(Kaggle.check()) } }) { Text(t("فحص", "Check"), color = Gold) }
    }
    Row {
        TextButton({ Store.appScope.launch { setDiag(t("جارٍ الرفع إلى Kaggle…", "Pushing to Kaggle…")); setDiag(Kaggle.push()) } }) { Text(t("رفع الدماغ", "Push brain"), color = Gold) }
        TextButton({ Store.appScope.launch { setDiag(Kaggle.pull()) } }) { Text(t("سحب الدماغ", "Pull brain"), color = Gold) }
    }

    G(t("النماذج المجانية على الهاتف", "Free models on this phone"), 17, true, Gold, Modifier.padding(top = 16.dp))
    G(t("يضيف تلقائياً: FreeLLMAPI وOmniRoute وOllama وPollinations وOpenCode وClaude Code وKilo، ويحدّث قوائم نماذجها بلا مفاتيح.",
        "Adds automatically: FreeLLMAPI, OmniRoute, Ollama, Pollinations, OpenCode, Claude Code and Kilo, and refreshes their model lists with no keys."), 12)
    Row {
        TextButton({ Store.appScope.launch { setDiag(t("جارٍ التسجيل…", "Registering…")); setDiag(FreeModels.autoRegister(act)) } }) { Text(t("إضافة الكل واستخدامه", "Add all & use"), color = Gold) }
        TextButton({ Store.appScope.launch { setDiag(FreeModels.cliStatus(act)) } }) { Text(t("أدوات الترملس", "Termux CLIs"), color = Gold) }
    }

    G(t("مفاتيح المزودين والتجديد", "Provider keys & renewal"), 17, true, Gold, Modifier.padding(top = 16.dp))
    Row {
        TextButton({ Store.appScope.launch { setDiag(KeyVault.report()) } }) { Text(t("صحة المفاتيح", "Key health"), color = Gold) }
        TextButton({ Store.appScope.launch { setDiag(t("جارٍ التجديد…", "Renewing…")); setDiag(RenewFlow.renewAll(act)) } }) { Text(t("تجديد المنتهي", "Renew expired"), color = Gold) }
    }
    val rp = Store.provs.firstOrNull { it.id == (Store.tokens["renew_pid"] ?: "") }
    if (rp != null) {
        G(t("تجديد ", "Renewing ") + rp.name + " — " + RenewFlow.keysPage(rp), 11, color = Gold)
        Row {
            TextButton({ web = if (web == rp.id) "" else rp.id }) { Text(if (web == rp.id) t("إغلاق الصفحة", "Close page") else t("فتح صفحة المفاتيح", "Open keys page"), color = Gold) }
        }
        if (web == rp.id) RenewWebView(rp, Modifier.fillMaxWidth().height(460.dp))
    }

    G(t("البريد المؤقت (instanttempemail)", "Temporary mail (instanttempemail)"), 17, true, Gold, Modifier.padding(top = 16.dp))
    G(t("افتح الصفحة مرة واحدة: التطبيق يلتقط العنوان والرسائل ويستخرج أكواد التحقق، ويستخدمها في التسجيل والتجديد.",
        "Open the page once: the app captures the address and messages, extracts verification codes, and uses them for sign-up and renewal."), 12)
    Row {
        TextButton({ web = if (web == "instant") "" else "instant" }) { Text(if (web == "instant") t("إغلاق", "Close") else t("فتح instanttempemail", "Open instanttempemail"), color = Gold) }
        TextButton({ Store.appScope.launch { setDiag(MailHub.inbox()) } }) { Text(t("قراءة الصناديق", "Read inboxes"), color = Gold) }
        TextButton({ Store.appScope.launch { setDiag(MailHub.newAddress()) } }) { Text(t("عنوان جديد", "New address"), color = Gold) }
    }
    if (web == "instant") Mail3View(Modifier.fillMaxWidth().height(460.dp))

    G(t("مجلس العقول (ذكاء المزودين مجتمعاً)", "Model council (providers combined)"), 17, true, Gold, Modifier.padding(top = 16.dp))
    G(t("يسأل ثلاثة مزودين مختلفين بالتوازي ويدمج إجاباتهم في واحدة، ويحفظ الناتج في الدماغ. استخدمه للمهام الصعبة وكتابة الأكواد.",
        "Asks three different providers in parallel, merges their answers into one, and saves the result in the brain. Use it for hard tasks and code."), 12)
    F(t("المهمة", "Goal"), goal) { goal = it }
    Row {
        TextButton({ Store.appScope.launch { setDiag(t("جارٍ جمع العقول…", "Consulting the council…")); setDiag(Intelligence.council(act, goal, "code")) } }) { Text(t("نفّذ بالمجلس", "Run council"), color = Gold) }
        TextButton({ Store.appScope.launch { setDiag(Intelligence.council(act, goal, "reason")) } }) { Text(t("تفكير", "Reason"), color = Gold) }
    }
}
