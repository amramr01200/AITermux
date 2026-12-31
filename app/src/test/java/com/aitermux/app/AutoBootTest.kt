package com.aitermux

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Tests for the automatic bootstrap planning rules: no Android objects, no shared state. */
class AutoBootTest {

    private fun r(name: String, install: String = "pkg install -y $name", start: String = "", check: String = "command -v $name", port: Int = 0) =
        Recipe("id-$name", name, install, start, port, check, "")

    @Test
    fun step_command_falls_back_to_check_for_a_cli_only_tool() {
        val cli = r("apktool")
        assertEquals("command -v apktool", Boot.stepCommand(cli, "start"))
        val srv = r("n8n", start = "nohup n8n start &")
        assertEquals("nohup n8n start &", Boot.stepCommand(srv, "start"))
        assertEquals("pkg install -y apktool", Boot.stepCommand(cli, "install"))
        assertEquals("command -v apktool", Boot.stepCommand(cli, "check"))
        val bare = Recipe("x", "bare", "", "", 0, "", "")
        assertEquals("", Boot.stepCommand(bare, "start"))
    }

    @Test
    fun boot_plan_installs_missing_and_starts_only_servers() {
        val cli = r("apktool")
        val srv = r("Ollama", start = "ollama serve", port = 11434)
        val okSrv = r("n8n", start = "n8n start", port = 5678)
        val plan = Boot.bootPlan(listOf(cli, srv, okSrv), mapOf(srv.id to true, okSrv.id to true))
        assertEquals(listOf(cli.id to "install", srv.id to "start", okSrv.id to "start"), plan.map { it.first.id to it.second })
    }

    @Test
    fun boot_plan_installs_then_starts_a_missing_server() {
        val srv = r("FreeLLMAPI", start = "npm run dev", port = 3001)
        val plan = Boot.bootPlan(listOf(srv), emptyMap())
        assertEquals(listOf("install", "start"), plan.map { it.second })
        assertTrue(Boot.bootPlan(listOf(srv), mapOf(srv.id to true)).map { it.second } == listOf("start"))
    }

    @Test
    fun missing_recipes_ignores_names_already_present_ignoring_case() {
        val have = listOf(r("apktool"), r("KalI Linux".replace("I", "i")))
        val want = listOf(r("APKTOOL"), r("Kali Linux"), r("Ollama"))
        assertEquals(listOf("Ollama"), Boot.missingRecipes(have, want).map { it.name })
    }

    @Test
    fun ollama_models_are_parsed_from_the_table_header_and_ansi_codes() {
        val out = "\u001B[1mNAME              ID              SIZE      MODIFIED\u001B[0m\n" +
            "qwen2.5:1.5b      a8b0c5157701    986 MB    2 hours ago\n" +
            "llama3.2:1b       baf6a787fdff    1.3 GB    3 days ago\n"
        assertEquals(listOf("qwen2.5:1.5b", "llama3.2:1b"), Boot.ollamaModels(out))
        assertTrue(Boot.ollamaAvailable(out))
        assertEquals(emptyList<String>(), Boot.ollamaModels("NAME    ID    SIZE    MODIFIED\n"))
        assertFalse(Boot.ollamaAvailable("bash: ollama: command not found"))
    }

    @Test
    fun a_small_model_is_pulled_only_when_ollama_has_none() {
        assertNull(Boot.modelPullCommand(listOf("qwen2.5:1.5b")))
        assertEquals("ollama pull qwen2.5:1.5b", Boot.modelPullCommand(emptyList()))
    }

    @Test
    fun kali_install_command_depends_on_proot_and_installed_distros() {
        val list = "Installed distributions:\n  * ubuntu\n  * debian\n"
        assertEquals(listOf("ubuntu", "debian"), Boot.installedDistros(list))
        assertEquals("pkg install -y proot-distro && proot-distro install kali 2>&1 | tail -n 25", Boot.kaliInstallCommand("", false))
        assertTrue(Boot.kaliInstallCommand(list, true)!!.startsWith("proot-distro install kali"))
        assertNull(Boot.kaliInstallCommand("  * kali (2.0)\n  * ubuntu\n", true))
    }

    @Test
    fun kali_tools_are_detected_from_command_v_output() {
        val out = "/usr/bin/nmap\n/usr/bin/sqlmap\nerror: nothing\n"
        assertEquals(listOf("nmap", "sqlmap"), Boot.kaliTools(out))
        assertEquals(listOf("caido-cli"), Boot.missingKaliTools(out))
        assertTrue(Boot.missingKaliTools("/usr/bin/nmap\n/usr/bin/sqlmap\n/usr/bin/caido-cli\n").isEmpty())
        val cmd = Boot.kaliToolsInstallCommand(listOf("caido-cli"))
        assertTrue(cmd.contains("proot-distro login kali") && cmd.contains("apt-get install -y caido-cli"))
    }

    @Test
    fun summary_counts_success_and_failure_lines() {
        assertEquals("✓ 2 · ✗ 1", Boot.summary(listOf("🔄 start", "✓ a", "  ✓ b", "✗ c", "· note")))
        assertEquals("✓ 0 · ✗ 0", Boot.summary(emptyList()))
    }

    @Test
    fun log_file_name_and_body_are_deterministic_and_complete() {
        val ts = 1767160000000L
        val name = Boot.logFileName(ts)
        assertTrue(Regex("aitermux-boot-\\d{8}-\\d{6}\\.txt").matches(name))
        assertEquals(name, Boot.logFileName(ts))
        val txt = Boot.logText(listOf("✓ a", "✗ b", "· note"), ts)
        assertTrue(txt.startsWith("AI+Termux — boot log — "))
        assertTrue(txt.contains("=".repeat(40)))
        assertTrue(txt.contains("✓ a\n✗ b\n· note"))
        assertTrue(txt.endsWith("\n"))
        assertTrue(Boot.logText(emptyList(), ts).contains("(empty)"))
        // every line is preserved in order, nothing truncated
        val many = (1..150).map { "line $it" }
        val body = Boot.logText(many, ts)
        assertTrue(many.all { body.contains(it) })
        assertTrue(body.indexOf("line 1\n") < body.indexOf("line 150"))
    }

    @Test
    fun models_already_on_disk_are_read_from_manifests_without_the_server() {
        val paths = listOf(
            "./registry.ollama.ai/library/qwen2.5/1.5b",
            "registry.ollama.ai/library/llama3.2/3b",
            "registry.ollama.ai/library/llama3.2/latest",
            "registry.ollama.ai/jimmy/model/tag",
            "hf.co/bartowski/Qwen2.5-7B-GGUF/Q4_K_M",
            "registry.ollama.ai/library/qwen2.5/1.5b",
            "registry.ollama.ai/library/broken/1b-partial",
            ""
        )
        val got = Boot.diskModels(paths)
        assertEquals(listOf(
            "qwen2.5:1.5b", "llama3.2:3b", "llama3.2:latest",
            "jimmy/model:tag", "bartowski/Qwen2.5-7B-GGUF:Q4_K_M"
        ), got)
        assertEquals(emptyList<String>(), Boot.diskModels(emptyList()))
        assertTrue(Boot.ollamaScanCommand().contains("/.ollama/models"))
        assertTrue(Boot.ollamaScanCommand().contains("manifests"))
        assertTrue(Boot.ollamaScanCommand().contains("find . -type f"))
    }

    @Test
    fun ubuntu_install_command_depends_on_proot_and_installed_distros() {
        assertNull(Boot.ubuntuInstallCommand("  * debian\n", false))
        assertTrue(Boot.ubuntuInstallCommand("  * debian\n", true)!!.startsWith("proot-distro install ubuntu"))
        assertNull(Boot.ubuntuInstallCommand("  * ubuntu\n  * kali\n", true))
    }
}
