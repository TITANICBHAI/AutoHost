package app.autohost.ui2.macro

import app.autohost.core.common.AhJson
import app.autohost.core.model.Bounds
import app.autohost.core.model.Selector
import app.autohost.core.model.SelectorEngine
import app.autohost.core.model.TaskManifest
import app.autohost.core.model.UiNode
import app.autohost.runtime.flow.FlowParser
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MacroCompilerTest {

    private val steps = listOf(
        MacroStep.OpenApp("com.android.chrome"),
        MacroStep.WaitFor("com.android.chrome", "Search", 10),
        MacroStep.Tap("com.android.chrome", "Search"),
        MacroStep.Notify("Done", "Chrome is open"),
        MacroStep.Ask("Continue?", "Press OK to go on"),
        MacroStep.Log("finished"),
    )
    private val macro = Macro("Morning Chrome!", "daily", mapOf("time" to "07:30"), steps)

    private fun ok(m: Macro, now: Long = 123456L): CompiledMacro =
        (MacroCompiler.compile(m, now) as MacroResult.Ok).compiled

    @Test fun `the compiled flow is accepted by the real flow parser`() {
        val c = ok(macro)
        val doc = FlowParser.parse(c.flowJson)
        assertEquals(6, doc.steps.size)
        assertEquals(listOf("launchApp", "waitUntil", "tapOn", "notify", "ask", "log"), doc.steps.map { it.command })
    }

    private fun commands(steps: List<MacroStep>, openFirst: Boolean = true): List<String> = FlowParser.parse(
        ok(Macro("Open first", "daily", mapOf("time" to "07:30"), steps, openFirst = openFirst)).flowJson,
    ).steps.map { it.command }

    @Test fun `given a macro that starts with a tap when compiled then it opens that app first`() {
        val tap = listOf(MacroStep.Tap("com.android.chrome", "OK"))
        assertEquals(listOf("launchApp", "tapOn"), commands(tap))
        assertEquals(listOf("tapOn"), commands(tap, openFirst = false))
        val c = ok(Macro("Open first", "daily", mapOf("time" to "07:30"), tap, openFirst = true))
        val manifest = AhJson.json.decodeFromString(TaskManifest.serializer(), c.taskJson)
        assertTrue("opening needs the launch grant", manifest.needs.capabilities.any { it.id == "device.app.launch" })
    }

    @Test fun `given a macro that starts blind when compiled then the opened app gets a moment`() {
        assertEquals(listOf("launchApp", "wait", "swipe"), commands(listOf(MacroStep.TapSpot("com.android.chrome"))))
    }

    @Test fun `given something already opens an app when compiled then nothing is added`() {
        val steps = listOf(MacroStep.OpenApp("com.android.chrome"), MacroStep.Tap("com.android.chrome", "OK"))
        assertEquals(listOf("launchApp", "tapOn"), commands(steps))
        assertEquals(listOf("notify"), commands(listOf(MacroStep.Notify("t", "x"))))
    }

    @Test fun `the compiled task decodes as a real manifest with scoped capabilities and a valid id`() {
        val c = ok(macro)
        val manifest = AhJson.json.decodeFromString(TaskManifest.serializer(), c.taskJson)
        assertEquals(c.taskId, manifest.id)
        assertTrue(Regex("^[a-z][a-z0-9]*(\\.[a-z0-9][a-z0-9-]*)+$").matches(manifest.id))
        assertEquals("flow", manifest.runtime.type)
        val ids = manifest.needs.capabilities.map { it.id }
        assertEquals(listOf("device.app.launch", "device.ui.observe", "device.ui.act", "notify.post", "ui.prompt"), ids)
        val scoped = manifest.needs.capabilities.first { it.id == "device.ui.act" }.scope!!["packages"]!!.jsonArray.map { it.jsonPrimitive.content }
        assertEquals(listOf("com.android.chrome"), scoped)
    }

    @Test fun `a macro that only logs asks for no capability`() {
        val c = ok(Macro("Just log", "charger_on", emptyMap(), listOf(MacroStep.Log("hi"))))
        val manifest = AhJson.json.decodeFromString(TaskManifest.serializer(), c.taskJson)
        assertTrue(manifest.needs.capabilities.isEmpty())
        assertEquals("power.connected", c.rule.source)
    }

    @Test fun `trigger params carry the right types`() {
        assertEquals("07:30", ok(macro).rule.params["time"]!!.jsonPrimitive.content)
        val delay = ok(Macro("Later", "delay", mapOf("seconds" to "90"), listOf(MacroStep.Log("x"))))
        assertEquals(90, delay.rule.params["seconds"]!!.jsonPrimitive.content.toInt())
        assertTrue(!delay.rule.params["seconds"]!!.jsonPrimitive.isString)
    }

    @Test fun `optional params that are blank are left out`() {
        val n = ok(Macro("Notif", "notification", mapOf("package" to "", "text_regex" to "code"), listOf(MacroStep.Log("x"))))
        assertEquals(setOf("text_regex"), n.rule.params.keys)
    }

    @Test fun `invalid macros are refused with plain messages and nothing is compiled`() {
        val bad = Macro(" ", "daily", mapOf("time" to "25:99"), listOf(MacroStep.Tap("chrome", ""), MacroStep.WaitFor("com.a.b", "x", 500)))
        val r = MacroCompiler.compile(bad, 1) as MacroResult.Invalid
        assertTrue(r.problems.any { it.contains("name") })
        assertTrue(r.problems.any { it.contains("07:30") })
        assertTrue(r.problems.any { it.contains("button text") })
        assertTrue(r.problems.any { it.contains("1 and 120") })
        assertTrue(MacroCompiler.validate(Macro("x", "nope", emptyMap(), emptyList())).size >= 2)
    }

    @Test fun `repeating is stored as one number of minutes and said back in hours`() {
        fun of(values: Map<String, String>) = Macro("One", "repeat", values, listOf(MacroStep.Log("x")))
        val both = ok(of(mapOf("start" to "05:00", "hours" to "2", "minutes" to "30")))
        assertEquals("time.interval", both.rule.source)
        assertEquals("""{"minutes":150,"start":"05:00","mode":"daily"}""", both.rule.params.toString())
        assertEquals(
            "Repeat every few hours or minutes: 2 h 30 min from 05:00, starts again each day",
            RuleWords.of("time.interval", both.rule.params.toString()),
        )
        val through = ok(of(mapOf("start" to "05:00", "hours" to "30", "mode" to "nonstop")))
        assertEquals("""{"minutes":1800,"start":"05:00","mode":"nonstop"}""", through.rule.params.toString())
        assertEquals(
            "Repeat every few hours or minutes: 30 h from 05:00, keeps counting",
            RuleWords.of("time.interval", through.rule.params.toString()),
        )
        assertEquals("180", ok(of(mapOf("start" to "05:00", "hours" to "3"))).rule.params["minutes"].toString())
        assertEquals("45", ok(of(mapOf("start" to "05:00", "minutes" to "45"))).rule.params["minutes"].toString())
        fun problems(values: Map<String, String>) = (MacroCompiler.compile(of(values), 1) as MacroResult.Invalid).problems
        val at = "start" to "05:00"
        assertTrue(problems(mapOf(at)).any { it.contains("how often") })
        assertTrue(problems(mapOf("hours" to "3")).any { it.contains("is required") })
        assertTrue(problems(mapOf(at, "hours" to "200")).any { it.contains("one week") })
        assertTrue(problems(mapOf(at, "minutes" to "0")).any { it.contains("1 or more") })
        assertTrue(problems(mapOf(at, "hours" to "24")).any { it.contains("under 24 hours") })
        assertTrue(problems(mapOf(at, "hours" to "3", "mode" to "sometimes")).any { it.contains("how it repeats") })
    }

    @Test fun `every when kind compiles to a source the trigger schema knows`() {
        val schemaSources = java.io.File(repoRoot(), "schemas/trigger-rule.schema.json").readText()
        WhenKinds.all.forEach { assertTrue(it.source, schemaSources.contains("\"${it.source}\"")) }
        assertEquals(WhenKinds.all.size, WhenKinds.all.map { it.id }.toSet().size)
    }

    @Test fun `slug and ids are safe and unique per time`() {
        assertEquals("morning-chrome", MacroCompiler.slug("Morning Chrome!"))
        assertEquals("macro", MacroCompiler.slug("!!!"))
        assertTrue(ok(macro, 1000L).taskId != ok(macro, 999_999_999L).taskId)
        assertTrue(ok(macro).folderName.startsWith("macro-"))
    }

    // ---- INT-M1: one macro that runs at several times a day ----

    private fun many(times: String) = Macro("Make and post", "daily_many", mapOf("times" to times), listOf(MacroStep.Log("go")))

    private fun timeOf(rule: TriggerRuleSpec) = rule.params["time"]!!.jsonPrimitive.content

    @Test fun `several times a day makes one rule per time in the order written`() {
        val c = ok(many("18:00, 09:00"))
        assertEquals(listOf("18:00", "09:00"), c.rules.map { timeOf(it) })
        assertTrue(c.rules.all { it.source == "time.daily" && it.params.keys == setOf("time") })
        assertEquals("18:00", timeOf(c.rule))
        assertEquals(1, c.moreRules.size)
    }

    @Test fun `commas, semicolons and spaces all separate the times and one time still works`() {
        assertEquals(listOf("07:00", "12:30", "21:45"), MacroCompiler.times(" 07:00;12:30   21:45, "))
        val one = ok(many("09:00"))
        assertEquals(1, one.rules.size)
        assertTrue(one.moreRules.isEmpty())
    }

    @Test fun `times that are wrong, repeated, too many or missing are refused in plain words`() {
        fun problems(text: String) = (MacroCompiler.compile(many(text), 1) as MacroResult.Invalid).problems
        fun clock(count: Int) = (0 until count).joinToString(", ") { it.toString().padStart(2, '0') + ":00" }
        assertTrue(problems("09:00, 7:5").any { it.contains("must look like 09:00, 18:00") })
        assertTrue(problems("25:00").any { it.contains("must look like") })
        assertTrue(problems(",").any { it.contains("must look like") })
        assertTrue(problems("09:00, 09:00").any { it.contains("same time twice") })
        assertTrue(problems(clock(13)).any { it.contains("at most 12") })
        assertTrue(problems("   ").any { it.contains("is required") })
        assertEquals(12, ok(many(clock(12))).rules.size)
    }

    @Test fun `every other way of starting a macro still makes exactly one rule`() {
        WhenKinds.all.filter { it.id != "daily_many" }.forEach { k ->
            // repeating needs one of its two boxes although neither is required alone
            val values = k.params.filter { it.required || k.source == "time.interval" }.associate { p ->
                p.key to when (p.kind) {
                    ParamKind.TIME -> "07:30"
                    ParamKind.NUMBER -> "60"
                    ParamKind.PACKAGE -> "com.example.app"
                    ParamKind.DAYS -> "1,5"
                    ParamKind.PERCENT -> "80"
                    ParamKind.REPEAT_MODE -> "nonstop"
                    else -> "word"
                }
            }
            val c = ok(Macro("One", k.id, values, listOf(MacroStep.Log("x"))))
            assertEquals("${k.id} makes one rule", 1, c.rules.size)
            assertEquals("${k.id} keeps its source", k.source, c.rule.source)
            k.fixed.forEach { (key, value) -> assertEquals(value, c.rule.params[key]!!.jsonPrimitive.content) }
            assertEquals("${k.id} is said back", true, RuleWords.of(c.rule.source, c.rule.params.toString()).startsWith(k.label))
        }
    }

    @Test fun `chosen days and a battery level are stored as numbers and wrong ones are refused`() {
        fun of(whenId: String, values: Map<String, String>) = Macro("One", whenId, values, listOf(MacroStep.Log("x")))
        val weekly = ok(of("weekly", mapOf("days" to "5,1", "time" to "07:30")))
        assertEquals("""[1,5]""", weekly.rule.params["days"].toString())
        assertEquals("Chosen days at a time: Mon, Fri at 07:30", RuleWords.of("time.weekly", weekly.rule.params.toString()))
        val battery = ok(of("battery_drops", mapOf("percent" to "30")))
        assertEquals("30", battery.rule.params["percent"].toString())
        assertEquals("Battery drops to a level: 30%", RuleWords.of("battery.level", battery.rule.params.toString()))
        fun problems(m: Macro) = (MacroCompiler.compile(m, 1) as MacroResult.Invalid).problems
        assertTrue(problems(of("weekly", mapOf("days" to "8", "time" to "07:30"))).any { it.contains("at least one day") })
        assertTrue(problems(of("battery_reaches", mapOf("percent" to "101"))).any { it.contains("from 1 to 100") })
        assertEquals("1,3", Weekdays.toggled("1", 3))
        assertEquals("", Weekdays.toggled("1", 1))
    }

    // ---- INT-C1: values a macro can be given, and the steps that join macros, scripts and results ----

    private val video = "com.example.video"
    private val tool = "app.autohost.script.make-video"

    private fun macroOf(vararg s: MacroStep, inputs: List<NamedValue> = emptyList()) =
        Macro("Test macro", "charger_on", emptyMap(), s.toList(), inputs)

    private fun json(text: String) = AhJson.json.parseToJsonElement(text).jsonObject

    private fun flowStep(c: CompiledMacro, index: Int, command: String) =
        json(c.flowJson)["steps"]!!.jsonArray[index].jsonObject[command]!!.jsonObject

    private fun execution(c: CompiledMacro, key: String) =
        json(c.taskJson)["execution"]!!.jsonObject[key]!!.jsonPrimitive.content.toInt()

    @Test fun `typing scrolling key presses and a result compile to flow steps the real parser accepts`() {
        val c = ok(
            macroOf(
                MacroStep.Tap(video, "Search"),
                MacroStep.TypeText(video, "", "cats"),
                MacroStep.TypeText(video, "Title", "A title"),
                MacroStep.Scroll(video, "up"),
                MacroStep.PressKey(video, "enter"),
                MacroStep.Finish("DONE", listOf(NamedValue("count", "3"))),
            ),
        )
        val doc = FlowParser.parse(c.flowJson)
        assertEquals(listOf("tapOn", "inputText", "inputText", "scroll", "pressKey", "setResult"), doc.steps.map { it.command })
        val focused = flowStep(c, 1, "inputText")["into"]!!.jsonObject
        val boxClass = focused["class"]!!.jsonObject
        assertEquals("regex", boxClass["mode"]!!.jsonPrimitive.content)
        val pattern = Regex(boxClass["value"]!!.jsonPrimitive.content)
        assertTrue(pattern.containsMatchIn("android.widget.EditText"))
        assertTrue(pattern.containsMatchIn("android.widget.AutoCompleteTextView"))
        assertTrue(pattern.containsMatchIn("android.widget.MultiAutoCompleteTextView"))
        assertTrue(!pattern.containsMatchIn("android.widget.Button"))
        assertEquals("true", focused["focused"]!!.jsonPrimitive.content)
        assertEquals("cats", flowStep(c, 1, "inputText")["text"]!!.jsonPrimitive.content)
        val named = flowStep(c, 2, "inputText")["into"]!!.jsonObject["text"]!!.jsonObject
        assertEquals("Title", named["value"]!!.jsonPrimitive.content)
        assertEquals("contains", named["mode"]!!.jsonPrimitive.content)
        assertEquals("up", flowStep(c, 3, "scroll")["direction"]!!.jsonPrimitive.content)
        assertEquals("enter", flowStep(c, 4, "pressKey")["key"]!!.jsonPrimitive.content)
        val result = flowStep(c, 5, "setResult")
        assertEquals("DONE", result["code"]!!.jsonPrimitive.content)
        assertEquals("3", result["data"]!!.jsonObject["count"]!!.jsonPrimitive.content)
    }

    @Test fun `typing scrolling and key presses ask for screen access to that app only`() {
        val c = ok(macroOf(MacroStep.TypeText(video, "", "x"), MacroStep.Scroll(video, "down"), MacroStep.PressKey(video, "back")))
        val manifest = AhJson.json.decodeFromString(TaskManifest.serializer(), c.taskJson)
        assertEquals(listOf("device.ui.observe", "device.ui.act"), manifest.needs.capabilities.map { it.id })
        manifest.needs.capabilities.forEach { cap ->
            assertEquals(listOf(video), cap.scope!!["packages"]!!.jsonArray.map { it.jsonPrimitive.content })
        }
    }

    private fun actScope(c: CompiledMacro) =
        AhJson.json.decodeFromString(TaskManifest.serializer(), c.taskJson).needs.capabilities.first { it.id == "device.ui.act" }.scope!!

    /**
     * What the phone side reads: the broker's own flag reader, over the grant a run of this macro would get. The phone
     * refuses swipes without allow_coordinates and every key except Back without allow_global, and reads an absent flag as
     * false for a grant that lists packages. The compiler used to set neither, so Scroll and Home or Enter steps failed.
     */
    private fun flag(c: CompiledMacro, name: String): Boolean? =
        app.autohost.core.broker.CallContext(
            runId = "r", taskId = "t", profileId = null, grants = mapOf("device.ui.act" to actScope(c)), nowMs = 0L,
        ).scopeFlag("device.ui.act", name)

    @Test fun `a scroll step asks for the swipe flag the phone side requires and nothing more`() {
        val c = ok(macroOf(MacroStep.Scroll(video, "down")))
        assertEquals(true, flag(c, "allow_coordinates"))
        assertEquals(false, flag(c, "allow_global"))
    }

    @Test fun `a key other than Back asks for the system key flag and Back alone does not`() {
        assertEquals(true, flag(ok(macroOf(MacroStep.PressKey(video, "home"))), "allow_global"))
        assertEquals(true, flag(ok(macroOf(MacroStep.PressKey(video, "enter"))), "allow_global"))
        assertEquals(false, flag(ok(macroOf(MacroStep.PressKey(video, "back"))), "allow_global"))
        assertEquals(false, flag(ok(macroOf(MacroStep.PressKey(video, "home"))), "allow_coordinates"))
    }

    @Test fun `a saved spot reaches the flow and asks for the coordinate flag, but never for an optional step`() {
        val spot = Spot(40, 60)
        val c = ok(
            macroOf(
                MacroStep.Tap(video, "Search", backup = spot),
                MacroStep.LongPress(video, "Create", backup = spot),
                MacroStep.Tap(video, "Close", optional = true, backup = spot),
            ),
        )
        assertEquals(listOf("tapOn", "longPressOn", "tapOn"), FlowParser.parse(c.flowJson).steps.map { it.command })
        for ((index, command) in listOf(0 to "tapOn", 1 to "longPressOn")) {
            val at = flowStep(c, index, command)["orAt"]!!.jsonObject
            assertEquals("40%", at["x"]!!.jsonPrimitive.content)
            assertEquals("60%", at["y"]!!.jsonPrimitive.content)
        }
        assertEquals(null, flowStep(c, 2, "tapOn")["orAt"])
        assertEquals(true, flag(c, "allow_coordinates"))
        val optionalOnly = ok(macroOf(MacroStep.Tap(video, "Close", optional = true, backup = spot)))
        assertEquals(false, flag(optionalOnly, "allow_coordinates"))
    }

    @Test fun `a macro that only taps and types asks for no flags`() {
        val c = ok(macroOf(MacroStep.Tap(video, "Search"), MacroStep.TypeText(video, "", "x")))
        assertEquals(false, flag(c, "allow_coordinates"))
        assertEquals(false, flag(c, "allow_global"))
    }

    @Test fun `run another task compiles to runTask and asks to run exactly that task`() {
        val c = ok(
            macroOf(
                MacroStep.RunTask(tool, listOf(NamedValue("topic", "{topic}"), NamedValue("mode", "short")), 120, "made"),
                MacroStep.Notify("Made", "{made.code}"),
                inputs = listOf(NamedValue("topic", "cats")),
            ),
        )
        val doc = FlowParser.parse(c.flowJson)
        assertEquals(listOf("runTask", "notify"), doc.steps.map { it.command })
        val run = flowStep(c, 0, "runTask")
        assertEquals(tool, run["task"]!!.jsonPrimitive.content)
        assertEquals("\${topic}", run["args"]!!.jsonObject["topic"]!!.jsonPrimitive.content)
        assertEquals("short", run["args"]!!.jsonObject["mode"]!!.jsonPrimitive.content)
        assertEquals("made", run["into"]!!.jsonPrimitive.content)
        assertEquals(120, run["timeout"]!!.jsonPrimitive.content.toInt())
        assertEquals("\${env.made.code}", flowStep(c, 1, "notify")["text"]!!.jsonPrimitive.content)
        val manifest = AhJson.json.decodeFromString(TaskManifest.serializer(), c.taskJson)
        val grant = manifest.needs.capabilities.first { it.id == "tasks.run" }
        assertEquals(listOf(tool), grant.scope!!["tasks"]!!.jsonArray.map { it.jsonPrimitive.content })
        assertEquals("tasks.run", manifest.needs.capabilities.last().id)
    }

    @Test fun `a run another task step without inputs or a kept answer leaves those keys out`() {
        val c = ok(macroOf(MacroStep.RunTask(tool, emptyList(), 30, " ")))
        val run = flowStep(c, 0, "runTask")
        assertEquals(setOf("task", "timeout"), run.keys)
        assertEquals(listOf("runTask"), FlowParser.parse(c.flowJson).steps.map { it.command })
    }

    @Test fun `values the macro can be given become the inputs of its flow with their defaults`() {
        val c = ok(macroOf(MacroStep.Log("Hello {who}"), inputs = listOf(NamedValue("who", "world"), NamedValue("blank", ""))))
        val doc = FlowParser.parse(c.flowJson)
        assertEquals("world", doc.env["who"]!!.jsonPrimitive.content)
        assertEquals("", doc.env["blank"]!!.jsonPrimitive.content)
        assertEquals("Hello \${who}", flowStep(c, 0, "log")["message"]!!.jsonPrimitive.content)
        assertNull(json(ok(macro).flowJson)["env"])
    }

    @Test fun `braces become flow placeholders only for names the macro knows`() {
        val known = setOf("who", "r")
        assertEquals("Hi \${who}!", MacroCompiler.expand("Hi {who}!", known))
        assertEquals("\${env.r.data.title}", MacroCompiler.expand("{r.data.title}", known))
        assertEquals("Hi {other}", MacroCompiler.expand("Hi {other}", known))
        assertEquals("\${who}", MacroCompiler.expand("\${who}", known))
        assertEquals("{} {1} { who }", MacroCompiler.expand("{} {1} { who }", known))
        assertEquals(listOf("a", "b"), MacroCompiler.unknownNames("{a} {who} {b} {a}", known))
    }

    @Test fun `a saved answer can be used by later steps but not by earlier ones`() {
        val later = macroOf(
            MacroStep.RunTask(tool, emptyList(), 60, "r"),
            MacroStep.Log("code {r.code}, title {r.data.title}"),
        )
        assertTrue(MacroCompiler.validate(later).isEmpty())
        assertEquals(
            "code \${env.r.code}, title \${env.r.data.title}",
            flowStep(ok(later), 1, "log")["message"]!!.jsonPrimitive.content,
        )
        val earlier = macroOf(MacroStep.Log("code {r.code}"), MacroStep.RunTask(tool, emptyList(), 60, "r"))
        assertTrue(MacroCompiler.validate(earlier).any { it.contains("{r}") && it.contains("not an input or a saved value") })
    }

    @Test fun `a name nothing provides is refused in every text a step has`() {
        val bad = macroOf(
            MacroStep.Notify("Hi {a}", "text {b}"),
            MacroStep.Ask("t", "m {c}"),
            MacroStep.Log("{d}"),
            MacroStep.TypeText(video, "", "{e}"),
            MacroStep.RunTask(tool, listOf(NamedValue("x", "{f}")), 60, ""),
            MacroStep.Finish("{g}", listOf(NamedValue("y", "{h}"))),
        )
        val problems = MacroCompiler.validate(bad)
        listOf("a", "b", "c", "d", "e", "f", "g", "h").forEach { n ->
            assertTrue(n, problems.any { it.contains("{" + n + "}") })
        }
    }

    @Test fun `names must be plain and unique and not one AutoHost uses itself`() {
        val p = MacroCompiler.validate(
            macroOf(MacroStep.Log("x"), inputs = listOf(NamedValue("a"), NamedValue("a"), NamedValue("2b"), NamedValue("env"))),
        )
        assertTrue(p.any { it.contains("repeats the name a") })
        assertTrue(p.any { it.contains("letters, numbers and _") })
        assertTrue(p.any { it.contains("used by AutoHost itself") })
        val clash = MacroCompiler.validate(
            macroOf(MacroStep.RunTask(tool, emptyList(), 60, "a"), inputs = listOf(NamedValue("a"))),
        )
        assertTrue(clash.any { it.contains("already used") })
        val twice = MacroCompiler.validate(
            macroOf(MacroStep.RunTask(tool, listOf(NamedValue("k", "1"), NamedValue("k", "2")), 60, "")),
        )
        assertTrue(twice.any { it.contains("named k twice") })
    }

    @Test fun `the new steps are checked with plain messages`() {
        val p = MacroCompiler.validate(
            macroOf(
                MacroStep.TypeText("chrome", "", ""),
                MacroStep.Scroll(video, "sideways"),
                MacroStep.PressKey(video, "volume"),
                MacroStep.RunTask("Make Video", emptyList(), 0, ""),
                MacroStep.RunTask(tool, emptyList(), 601, ""),
                MacroStep.Finish(" ", emptyList()),
                MacroStep.Log("after the finish"),
            ),
        )
        assertTrue(p.any { it.contains("Type text") && it.contains("needs an app") })
        assertTrue(p.any { it.contains("text to type") })
        assertTrue(p.any { it.contains("needs a direction") })
        assertTrue(p.any { it.contains("needs a key") })
        assertTrue(p.any { it.contains("needs the task to run") })
        assertEquals(2, p.count { it.contains("between 1 and 600 seconds") })
        assertTrue(p.any { it.contains("must be the last step") })
        assertTrue(p.any { it.contains("needs a result word") })
    }

    @Test fun `waiting for another task lengthens the run and idle limits by the wait`() {
        val plain = ok(macro) // its "Wait for text" (10 s) and its tap (10 s to find the button) count too
        assertEquals(6, execution(plain, "timeout_minutes"))
        assertEquals(140, execution(plain, "idle_timeout_seconds"))
        val waits = ok(macroOf(MacroStep.RunTask(tool, emptyList(), 120, ""), MacroStep.RunTask(tool, emptyList(), 300, "")))
        assertEquals(12, execution(waits, "timeout_minutes"))
        assertEquals(540, execution(waits, "idle_timeout_seconds"))
        val longest = ok(macroOf(MacroStep.RunTask(tool, emptyList(), 600, ""), MacroStep.RunTask(tool, emptyList(), 600, "")))
        assertEquals(25, execution(longest, "timeout_minutes"))
        assertEquals(1320, execution(longest, "idle_timeout_seconds"))
    }

    // INT-M1g: how long each element step looks for its button or field is set on the step.
    @Test fun `each step that acts on an element carries how long to look for it`() {
        val c = ok(
            macroOf(
                MacroStep.Tap(video, "Create"),
                MacroStep.LongPress(video, "Create", findSeconds = 30),
                MacroStep.TypeText(video, "", "hi", findSeconds = 0),
                MacroStep.ClearField(video, "Title", findSeconds = 90),
            ),
        )
        assertEquals("10", flowStep(c, 0, "tapOn")["timeout"]!!.jsonPrimitive.content)
        assertEquals("30", flowStep(c, 1, "longPressOn")["timeout"]!!.jsonPrimitive.content)
        assertEquals("0", flowStep(c, 2, "inputText")["timeout"]!!.jsonPrimitive.content)
        assertEquals("90", flowStep(c, 3, "eraseText")["timeout"]!!.jsonPrimitive.content)
        assertEquals(4, FlowParser.parse(c.flowJson).steps.size)
        assertEquals(250, execution(c, "idle_timeout_seconds"))
        val p = MacroCompiler.validate(
            macroOf(MacroStep.Tap(video, "Create", findSeconds = 601), MacroStep.ClearField(video, "Title", findSeconds = -1)),
        )
        assertEquals(2, p.count { it.contains("0 to 600 seconds") })
    }

    // INT-M1i: a Wait step, and a rest between steps that stays out of the way of Wait steps.
    @Test fun `a wait step waits and the pause goes between the other steps`() {
        val c = ok(
            macroOf(MacroStep.Log("a"), MacroStep.Log("b"), MacroStep.Wait("2.5"), MacroStep.Log("c"), MacroStep.Log("d"))
                .copy(pauseSeconds = "1,5"),
        )
        val doc = FlowParser.parse(c.flowJson)
        assertEquals(listOf("log", "wait", "log", "wait", "log", "wait", "log"), doc.steps.map { it.command })
        assertEquals("1500", flowStep(c, 1, "wait")["duration"]!!.jsonPrimitive.content)
        assertEquals("2500", flowStep(c, 3, "wait")["duration"]!!.jsonPrimitive.content)
        // 2.5 s of waiting and two rests of 1.5 s make 5.5 s, rounded up to 6
        assertEquals(126, execution(c, "idle_timeout_seconds"))
        assertEquals(1, FlowParser.parse(ok(macroOf(MacroStep.Log("a"))).flowJson).steps.size)
        val bad = MacroCompiler.validate(
            macroOf(MacroStep.Wait(""), MacroStep.Wait("0.05"), MacroStep.Wait("3601"), MacroStep.Wait("soon"))
                .copy(pauseSeconds = "61"),
        )
        assertEquals(4, bad.count { it.contains("wait between 0.1 and 3600 seconds") })
        assertEquals(1, bad.count { it.contains("The pause between steps is 0 to 60 seconds") })
        assertEquals(500L, MacroSteps.millisOf(" .5 "))
        assertEquals(null, MacroSteps.millisOf("1..5"))
    }

    @Test fun `a macro that only runs another task needs no screen access`() {
        val c = ok(macroOf(MacroStep.RunTask(tool, emptyList(), 60, "r"), MacroStep.Finish("DONE", emptyList())))
        val manifest = AhJson.json.decodeFromString(TaskManifest.serializer(), c.taskJson)
        assertEquals(listOf("tasks.run"), manifest.needs.capabilities.map { it.id })
        assertTrue(manifest.needs.apps.isEmpty())
        assertEquals("false", json(c.taskJson)["execution"]!!.jsonObject["ui_exclusive"]!!.jsonPrimitive.content)
    }

    @Test fun `a whole pipeline from the plan compiles and parses`() {
        val c = ok(
            Macro(
                "Make and post", "daily", mapOf("time" to "09:00"),
                listOf(
                    MacroStep.OpenApp(video),
                    MacroStep.Tap(video, "Create"),
                    MacroStep.RunTask(tool, listOf(NamedValue("topic", "{topic}")), 300, "info"),
                    MacroStep.TypeText(video, "Add a title", "{info.data.title}"),
                    MacroStep.PressKey(video, "back"),
                    MacroStep.Finish("POSTED", listOf(NamedValue("title", "{info.data.title}"))),
                ),
                listOf(NamedValue("topic", "cats")),
            ),
        )
        val doc = FlowParser.parse(c.flowJson)
        assertEquals(listOf("launchApp", "tapOn", "runTask", "inputText", "pressKey", "setResult"), doc.steps.map { it.command })
        assertEquals("cats", doc.env["topic"]!!.jsonPrimitive.content)
        assertEquals("\${env.info.data.title}", flowStep(c, 3, "inputText")["text"]!!.jsonPrimitive.content)
        val manifest = AhJson.json.decodeFromString(TaskManifest.serializer(), c.taskJson)
        assertEquals(
            listOf("device.app.launch", "device.ui.observe", "device.ui.act", "tasks.run"),
            manifest.needs.capabilities.map { it.id },
        )
    }

    @Test fun `lock steps compile to their commands, ask for their grants and open the app only after unlocking`() {
        val steps = listOf(MacroStep.UnlockPhone(lockAgain = false), MacroStep.Tap(video, "Create"), MacroStep.LockPhone)
        val c = ok(Macro("Night", "daily", mapOf("time" to "07:30"), steps, pauseSeconds = "0", openFirst = true))

        val doc = FlowParser.parse(c.flowJson)
        assertEquals(listOf("unlockScreen", "launchApp", "tapOn", "lockScreen"), doc.steps.map { it.command })
        assertEquals("false", flowStep(c, 0, "unlockScreen")["lockAgain"]!!.jsonPrimitive.content)
        val manifest = AhJson.json.decodeFromString(TaskManifest.serializer(), c.taskJson)
        assertEquals(
            listOf("device.app.launch", "device.ui.observe", "device.ui.act", "device.screen.control", "device.unlock"),
            manifest.needs.capabilities.map { it.id },
        )
    }

    @Test fun `say and vibrate compile to their commands and ask only for the sound permission`() {
        val macro = macroOf(MacroStep.Speak("Time to stop"), MacroStep.Vibrate("1.5")).copy(pauseSeconds = "0")

        val c = ok(macro)

        val doc = FlowParser.parse(c.flowJson)
        assertEquals(listOf("speak", "vibrate"), doc.steps.map { it.command })
        assertEquals("Time to stop", flowStep(c, 0, "speak")["text"]!!.jsonPrimitive.content)
        assertEquals("1500", flowStep(c, 1, "vibrate")["ms"]!!.jsonPrimitive.content)
        assertEquals(listOf("device.audio"), grants(c).map { it.id })
    }

    @Test fun `press Enter compiles to the enter key and asks for the right to press keys`() {
        val c = ok(macroOf(MacroStep.PressEnter(video)).copy(pauseSeconds = "0"))

        assertEquals("enter", flowStep(c, 0, "pressKey")["key"]!!.jsonPrimitive.content)
        val act = grants(c).single { it.id == "device.ui.act" }
        assertEquals("true", act.scope!!["allow_global"]!!.jsonPrimitive.content)
    }

    @Test fun `say needs words and vibrate a sensible time`() {
        val macro = macroOf(MacroStep.Speak("  "), MacroStep.Vibrate("11"))

        val problems = (MacroCompiler.compile(macro, 1) as MacroResult.Invalid).problems

        assertEquals(2, problems.size)
        assertTrue(problems[0], problems[0].contains("needs the words to say"))
        assertTrue(problems[1], problems[1].contains("between 0.1 and 10 seconds"))
    }

    @Test fun `an unlock step is refused for a start that is not a time`() {
        val macro = macroOf(MacroStep.WakeScreen, MacroStep.UnlockPhone())

        val problems = (MacroCompiler.compile(macro, 1) as MacroResult.Invalid).problems

        assertEquals(1, problems.size)
        assertTrue(problems.single(), problems.single().startsWith("Step 2 (Unlock the phone) only works"))
        ok(macro.copy(whenId = "delay", whenValues = mapOf("seconds" to "60")))
    }

    @Test fun `tapping words seen on the screen reads the screen and taps by place`() {
        val c = ok(
            macroOf(
                MacroStep.TapSeen(video, " Play now ", part = true, nth = 2, seconds = 7, optional = true),
                MacroStep.TapSeen(video, "OK"),
            ),
        )
        assertEquals(listOf("tapSeen", "tapSeen"), FlowParser.parse(c.flowJson).steps.map { it.command })
        val first = flowStep(c, 0, "tapSeen")
        assertEquals("Play now", first["text"]!!.jsonPrimitive.content)
        assertEquals("true", first["part"]!!.jsonPrimitive.content)
        assertEquals(2, first["nth"]!!.jsonPrimitive.content.toInt())
        assertEquals(7, first["timeout"]!!.jsonPrimitive.content.toInt())
        assertEquals("true", first["optional"]!!.jsonPrimitive.content)
        val plain = flowStep(c, 1, "tapSeen")
        assertNull(plain["part"])
        assertNull(plain["nth"])
        assertNull(plain["optional"])
        val manifest = AhJson.json.decodeFromString(TaskManifest.serializer(), c.taskJson)
        assertEquals(listOf("device.ui.observe", "device.ui.act", "vision.read"), manifest.needs.capabilities.map { it.id })
        val act = manifest.needs.capabilities.single { it.id == "device.ui.act" }.scope!!
        assertEquals("true", act["allow_coordinates"]!!.jsonPrimitive.content)
        assertEquals(listOf(video), act["packages"]!!.jsonArray.map { it.jsonPrimitive.content })
    }

    @Test fun `waiting for words seen on the screen only looks`() {
        val c = ok(macroOf(MacroStep.WaitSeen(video, "Done", seconds = 30, part = true, optional = true)))
        val wait = flowStep(c, 0, "waitSeen")
        assertEquals("Done", wait["text"]!!.jsonPrimitive.content)
        assertEquals(30, wait["timeout"]!!.jsonPrimitive.content.toInt())
        assertEquals("true", wait["part"]!!.jsonPrimitive.content)
        assertEquals("true", wait["optional"]!!.jsonPrimitive.content)
        val manifest = AhJson.json.decodeFromString(TaskManifest.serializer(), c.taskJson)
        assertEquals("no right to see the app's elements or to tap", listOf("vision.read"), manifest.needs.capabilities.map { it.id })
        assertEquals(listOf(video), manifest.needs.apps.map { it.packageName })
        assertTrue("the screen has to be on and unlocked", manifest.execution.needsUnlockedScreen)
    }

    @Test fun `words to look for are checked with plain messages`() {
        val p = MacroCompiler.validate(
            macroOf(
                MacroStep.TapSeen(video, "  "),
                MacroStep.TapSeen(video, "..."),
                MacroStep.TapSeen(video, "OK", nth = 0),
                MacroStep.WaitSeen(video, "OK", seconds = 500),
                MacroStep.WaitSeen(video, "{nothing}"),
                MacroStep.TapSeen("", "OK"),
            ),
        )
        assertTrue(p.any { it.startsWith("Step 1") && it.contains("needs the words") })
        assertTrue(p.any { it.startsWith("Step 2") && it.contains("needs the words") })
        assertTrue(p.any { it.startsWith("Step 3") && it.contains("which one") })
        assertTrue(p.any { it.startsWith("Step 4") && it.contains("between 1 and 120 seconds") })
        assertTrue(p.any { it.startsWith("Step 5") && it.contains("{nothing}") })
        assertTrue(p.any { it.startsWith("Step 6") && it.contains("needs an app") })
        assertEquals(6, p.size)
    }

    @Test fun `picture steps read the screen and only tapping may tap by place`() {
        val c = ok(
            macroOf(
                MacroStep.TapPicture(video, "AAAA", match = "loose", nth = 2, seconds = 7, optional = true),
                MacroStep.TapPicture(video, "AAAA"),
                MacroStep.WaitPicture(video, "BBBB", seconds = 30),
            ),
        )
        assertEquals(listOf("tapPicture", "tapPicture", "waitPicture"), FlowParser.parse(c.flowJson).steps.map { it.command })
        val first = flowStep(c, 0, "tapPicture")
        assertEquals("AAAA", first["image"]!!.jsonPrimitive.content)
        assertEquals("loose", first["match"]!!.jsonPrimitive.content)
        assertEquals(2, first["nth"]!!.jsonPrimitive.content.toInt())
        assertEquals(7, first["timeout"]!!.jsonPrimitive.content.toInt())
        assertEquals("true", first["optional"]!!.jsonPrimitive.content)
        val plain = flowStep(c, 1, "tapPicture")
        assertNull(plain["match"])
        assertNull(plain["nth"])
        assertNull(plain["optional"])
        assertEquals("BBBB", flowStep(c, 2, "waitPicture")["image"]!!.jsonPrimitive.content)
        val manifest = AhJson.json.decodeFromString(TaskManifest.serializer(), c.taskJson)
        assertEquals(listOf("device.ui.observe", "device.ui.act", "vision.read"), manifest.needs.capabilities.map { it.id })

        val waiting = ok(macroOf(MacroStep.WaitPicture(video, "BBBB")))
        val only = AhJson.json.decodeFromString(TaskManifest.serializer(), waiting.taskJson)
        assertEquals(listOf("vision.read"), only.needs.capabilities.map { it.id })
        assertTrue(only.execution.needsUnlockedScreen)
    }

    @Test fun `a picture step without a usable picture is refused in plain words`() {
        val p = MacroCompiler.validate(
            macroOf(
                MacroStep.TapPicture(video, ""),
                MacroStep.TapPicture(video, "A".repeat(600_000)),
                MacroStep.TapPicture(video, "AAAA", match = "near"),
                MacroStep.TapPicture(video, "AAAA", nth = 0),
                MacroStep.WaitPicture(video, "AAAA", seconds = 500),
                MacroStep.TapPicture("", "AAAA"),
            ),
        )
        assertTrue(p.any { it.startsWith("Step 1") && it.contains("needs a picture") })
        assertTrue(p.any { it.startsWith("Step 2") && it.contains("too big") })
        assertTrue(p.any { it.startsWith("Step 3") && it.contains("how close") })
        assertTrue(p.any { it.startsWith("Step 4") && it.contains("which one") })
        assertTrue(p.any { it.startsWith("Step 5") && it.contains("between 1 and 120 seconds") })
        assertTrue(p.any { it.startsWith("Step 6") && it.contains("needs an app") })
        assertEquals(6, p.size)
    }

    @Test fun `the step menu offers every kind of step once and a new step can start with the last app`() {
        val menu = MacroSteps.menu()
        assertEquals(39, menu.map { it.javaClass }.toSet().size)
        assertEquals(menu.size, menu.map { it.label }.toSet().size)
        // a heading that reads like a step would be two things to tap with one name
        val headings = MacroSteps.menuGroups().map { it.first }
        assertEquals(headings.size, headings.toSet().size)
        assertTrue(headings.none { heading -> menu.any { it.label == heading } })
        listOf(
            MacroStep.LongPress("", ""), MacroStep.ScrollTo("", ""), MacroStep.ClearField("", ""), MacroStep.Check("", ""),
            MacroStep.HideKeyboard(""), MacroStep.WaitNotification(""), MacroStep.ClearNotifications(""),
            MacroStep.Swipe(""), MacroStep.TapSpot(""), MacroStep.TapSeen("", ""), MacroStep.WaitSeen("", ""),
            MacroStep.TapPicture("", ""), MacroStep.WaitPicture("", ""),
        ).forEach { step ->
            assertEquals(step.label, video, MacroSteps.packageOf(MacroSteps.withPackage(step, video)))
        }
        assertEquals("", MacroSteps.lastPackage(emptyList()))
        val used = listOf(MacroStep.OpenApp(video), MacroStep.Log("x"), MacroStep.Tap("", "x"))
        assertEquals(video, MacroSteps.lastPackage(used))
        assertEquals(video, MacroSteps.packageOf(MacroSteps.withPackage(MacroStep.Scroll("", "down"), video)))
        assertEquals(video, MacroSteps.packageOf(MacroSteps.withPackage(MacroStep.ReadText("", "", ""), video)))
        assertNull(MacroSteps.packageOf(MacroSteps.withPackage(MacroStep.Log("x"), video)))
        // INT-N4b: a link's app means "open it in this app", so a new link does not start with the app the last step used
        assertEquals("", MacroSteps.packageOf(MacroSteps.withPackage(MacroStep.OpenLink(""), video)))
        assertEquals(video, MacroSteps.lastPackage(listOf(MacroStep.OpenLink("https://example.com/", video), MacroStep.Log("x"))))
    }

    // ---- INT-N1b: steps find their element through the accessibility nodes the phone already describes ----

    private val screen = listOf(
        UiNode(0, -1, 0, video, "android.widget.FrameLayout", "", "", "", Bounds(0, 0, 1000, 1000), emptySet()),
        button(1, "More", "", "com.example.video:id/more_first"),
        button(2, "Create", "Create video", "com.example.video:id/create"),
        button(3, "More", "", "com.example.video:id/more_second"),
        button(4, "Send", "Send message", "com.example.video:id/send_button"),
    )

    private fun button(index: Int, text: String, desc: String, id: String) = UiNode(
        index, 0, 1, video, "android.widget.Button", id, text, desc,
        Bounds(0, index * 100, 1000, index * 100 + 90), setOf("clickable"),
    )

    private val selectorParts = setOf("text", "desc", "id", "index")

    /**
     * The nodes of [screen] (as their snapshot positions) that the real flow parser and the real selector engine find for the
     * selector part of [body]; a step's other keys (waitToSettle, optional, into ...) are not part of the selector.
     */
    private fun found(body: JsonObject): List<Int> {
        val wire = FlowParser.toWireSelector(JsonObject(body.filterKeys { it in selectorParts }))
        return SelectorEngine.findAll(screen, AhJson.json.decodeFromJsonElement(Selector.serializer(), wire)).map { it.index }
    }

    @Test fun `a step can look for the words the description or the app name of an element and finds it`() {
        val c = ok(
            macroOf(
                MacroStep.Tap(video, "create"),
                MacroStep.Tap(video, "Create video", FindOptions(by = FindBy.DESCRIPTION)),
                MacroStep.Tap(video, "send_button", FindOptions(by = FindBy.ID)),
                MacroStep.Tap(video, "com.example.video:id/send_button", FindOptions(by = FindBy.ID)),
                MacroStep.Tap(video, "Creat", FindOptions(part = true)),
                MacroStep.Tap(video, "video", FindOptions(by = FindBy.DESCRIPTION, part = true)),
                MacroStep.Tap(video, "Creat"),
                MacroStep.TypeText(video, "send_button", "hi", FindOptions(by = FindBy.ID)),
            ),
        )
        assertEquals(8, FlowParser.parse(c.flowJson).steps.size)
        assertEquals("every way of writing it finds the one element", listOf(2), found(flowStep(c, 0, "tapOn")))
        assertEquals(listOf(2), found(flowStep(c, 1, "tapOn")))
        assertEquals("a short name finds the element whose id ends with it", listOf(4), found(flowStep(c, 2, "tapOn")))
        assertEquals(listOf(4), found(flowStep(c, 3, "tapOn")))
        assertEquals("part of the words is enough only when asked for", listOf(2), found(flowStep(c, 4, "tapOn")))
        assertEquals(listOf(2), found(flowStep(c, 5, "tapOn")))
        assertEquals(emptyList<Int>(), found(flowStep(c, 6, "tapOn")))
        assertEquals(listOf(4), found(flowStep(c, 7, "inputText")["into"]!!.jsonObject))
        assertEquals(setOf("desc", "waitToSettle", "timeout"), flowStep(c, 1, "tapOn").keys)
    }

    @Test fun `the part of it option only changes words and descriptions and never an element name`() {
        val c = ok(macroOf(MacroStep.Tap(video, "send_butt", FindOptions(by = FindBy.ID, part = true))))
        assertEquals("send_butt", flowStep(c, 0, "tapOn")["id"]!!.jsonArray.single().jsonPrimitive.content)
        assertEquals(emptyList<Int>(), found(flowStep(c, 0, "tapOn")))
    }

    @Test fun `which one counts from the first and picks the match in the order the app lists them`() {
        val c = ok(
            macroOf(
                MacroStep.Tap(video, "More"),
                MacroStep.Tap(video, "More", FindOptions(nth = 2)),
                MacroStep.WaitFor(video, "More", 5, FindOptions(nth = 2)),
                MacroStep.Tap(video, "More", FindOptions(nth = 3)),
            ),
        )
        assertNull(flowStep(c, 0, "tapOn")["index"])
        assertEquals("without a number both match and a tap uses the first", listOf(1, 3), found(flowStep(c, 0, "tapOn")))
        assertEquals(1, flowStep(c, 1, "tapOn")["index"]!!.jsonPrimitive.content.toInt())
        assertEquals(listOf(3), found(flowStep(c, 1, "tapOn")))
        assertEquals(listOf(3), found(flowStep(c, 2, "waitUntil")["visible"]!!.jsonObject))
        assertEquals("there is no third one", emptyList<Int>(), found(flowStep(c, 3, "tapOn")))
    }

    @Test fun `a step can be skipped when its element is missing and a wait can be for it to go away`() {
        val c = ok(
            macroOf(
                MacroStep.Tap(video, "Skip", optional = true),
                MacroStep.Tap(video, "Next"),
                MacroStep.WaitFor(video, "Loading", 30, gone = true),
                MacroStep.WaitFor(video, "Banner", 5, optional = true),
            ),
        )
        assertEquals(listOf("tapOn", "tapOn", "waitUntil", "waitUntil"), FlowParser.parse(c.flowJson).steps.map { it.command })
        assertEquals("true", flowStep(c, 0, "tapOn")["optional"]!!.jsonPrimitive.content)
        assertNull(flowStep(c, 1, "tapOn")["optional"])
        val gone = flowStep(c, 2, "waitUntil")
        assertNull(gone["visible"])
        assertEquals("Loading", gone["notVisible"]!!.jsonObject["text"]!!.jsonArray.single().jsonPrimitive.content)
        assertEquals(30, gone["timeout"]!!.jsonPrimitive.content.toInt())
        assertNull(gone["optional"])
        val patient = flowStep(c, 3, "waitUntil")
        assertEquals("true", patient["optional"]!!.jsonPrimitive.content)
        assertEquals("Banner", patient["visible"]!!.jsonObject["text"]!!.jsonArray.single().jsonPrimitive.content)
    }

    @Test fun `reading text from the screen keeps the text of one element for later steps and only looks`() {
        val c = ok(
            macroOf(
                MacroStep.OpenApp(video),
                MacroStep.ReadText(video, "Create video", "idea", FindOptions(by = FindBy.DESCRIPTION)),
                MacroStep.Log("the idea is {idea}"),
                MacroStep.Finish("DONE", listOf(NamedValue("idea", "{idea}"))),
            ),
        )
        assertEquals(listOf("launchApp", "copyTextFrom", "log", "setResult"), FlowParser.parse(c.flowJson).steps.map { it.command })
        val read = flowStep(c, 1, "copyTextFrom")
        assertEquals("idea", read["into"]!!.jsonPrimitive.content)
        assertEquals("exactly one element is needed, so the first match is named even when no number is chosen", 0, read["index"]!!.jsonPrimitive.content.toInt())
        assertEquals(listOf(2), found(read))
        assertEquals("the idea is \${idea}", flowStep(c, 2, "log")["message"]!!.jsonPrimitive.content)
        assertEquals("\${idea}", flowStep(c, 3, "setResult")["data"]!!.jsonObject["idea"]!!.jsonPrimitive.content)
        val manifest = AhJson.json.decodeFromString(TaskManifest.serializer(), c.taskJson)
        assertEquals(listOf("device.app.launch", "device.ui.observe"), manifest.needs.capabilities.map { it.id })
        val only = AhJson.json.decodeFromString(TaskManifest.serializer(), ok(macroOf(MacroStep.ReadText(video, "Title", "t"))).taskJson)
        assertEquals("reading never asks for the right to tap", listOf("device.ui.observe"), only.needs.capabilities.map { it.id })
        assertEquals(listOf(video), only.needs.capabilities.single().scope!!["packages"]!!.jsonArray.map { it.jsonPrimitive.content })
    }

    @Test fun `a name read from the screen cannot repeat an input or another saved value`() {
        val p = MacroCompiler.validate(
            macroOf(
                MacroStep.ReadText(video, "A", "idea"),
                MacroStep.ReadText(video, "B", "idea"),
                MacroStep.ReadText(video, "C", "who"),
                inputs = listOf(NamedValue("who")),
            ),
        )
        assertEquals(2, p.count { it.contains("already used") })
    }

    @Test fun `finding options are checked with plain messages`() {
        val p = MacroCompiler.validate(
            macroOf(
                MacroStep.Tap(video, " ", FindOptions(by = FindBy.DESCRIPTION)),
                MacroStep.Tap(video, "Send message", FindOptions(by = FindBy.ID)),
                MacroStep.WaitFor(video, "x", 5, FindOptions(nth = 0)),
                MacroStep.WaitFor(video, "x", 5, FindOptions(nth = 51)),
                MacroStep.ReadText(video, "", "", FindOptions(by = FindBy.ID)),
            ),
        )
        assertTrue(p.any { it.contains("Step 1") && it.contains("the button description") })
        assertTrue(p.any { it.contains("Step 2") && it.contains("send_button") })
        assertEquals(2, p.count { it.contains("which one") })
        assertTrue(p.any { it.contains("Step 5") && it.contains("the name in the app (id) of the element to read") })
        assertTrue(p.any { it.contains("Step 5") && it.contains("the saved text") })
    }

    @Test fun `the words the editor shows for each way of finding are filled in and a field label starts as part of the words`() {
        assertEquals("Button text", FindLabels.target(MacroStep.Tap("", ""), FindBy.WORDS))
        assertEquals("Button description", FindLabels.target(MacroStep.Tap("", ""), FindBy.DESCRIPTION))
        assertEquals("Words on the element to read", FindLabels.target(MacroStep.ReadText("", "", ""), FindBy.WORDS))
        assertEquals(FindOptions(part = true), MacroSteps.defaultFind(MacroStep.TypeText("", "", "")))
        assertEquals(FindOptions(), MacroSteps.defaultFind(MacroStep.Tap("", "")))
        val finders = listOf(
            MacroStep.Tap("", ""), MacroStep.WaitFor("", "", 1), MacroStep.TypeText("", "", ""), MacroStep.ReadText("", "", ""),
            MacroStep.LongPress("", ""), MacroStep.ScrollTo("", ""), MacroStep.ClearField("", ""), MacroStep.Check("", ""),
        )
        FindBy.entries.forEach { by ->
            finders.forEach { step ->
                assertTrue(step.label + " / " + by, FindLabels.target(step, by).isNotBlank())
                assertTrue(step.label + " / " + by, FindLabels.missing(step, by).isNotBlank())
            }
        }
    }

    // ---- INT-N3b: press and hold, scroll until it shows, clear a field, check the screen, hide the keyboard ----

    private fun grants(c: CompiledMacro) = AhJson.json.decodeFromString(TaskManifest.serializer(), c.taskJson).needs.capabilities

    @Test fun `the new screen steps compile to flow steps the real parser accepts and find their element`() {
        val c = ok(
            macroOf(
                MacroStep.LongPress(video, "create"),
                MacroStep.ScrollTo(video, "Send message", "up", FindOptions(by = FindBy.DESCRIPTION)),
                MacroStep.ClearField(video, ""),
                MacroStep.ClearField(video, "send_button", FindOptions(by = FindBy.ID)),
                MacroStep.Check(video, "create"),
                MacroStep.Check(video, "Loading", absent = true),
                MacroStep.HideKeyboard(video),
            ),
        )
        assertEquals(
            listOf("longPressOn", "scrollUntilVisible", "eraseText", "eraseText", "assertVisible", "assertNotVisible", "hideKeyboard"),
            FlowParser.parse(c.flowJson).steps.map { it.command },
        )
        assertEquals(listOf(2), found(flowStep(c, 0, "longPressOn")))
        assertEquals("true", flowStep(c, 0, "longPressOn")["waitToSettle"]!!.jsonPrimitive.content)
        assertEquals(listOf(4), found(flowStep(c, 1, "scrollUntilVisible")))
        assertEquals("up", flowStep(c, 1, "scrollUntilVisible")["direction"]!!.jsonPrimitive.content)
        val blank = flowStep(c, 2, "eraseText")["into"]!!.jsonObject
        assertEquals("regex", blank["class"]!!.jsonObject["mode"]!!.jsonPrimitive.content)
        assertEquals("true", blank["focused"]!!.jsonPrimitive.content)
        assertEquals(listOf(4), found(flowStep(c, 3, "eraseText")["into"]!!.jsonObject))
        assertEquals(listOf(2), found(flowStep(c, 4, "assertVisible")))
        assertEquals("Loading", flowStep(c, 5, "assertNotVisible")["text"]!!.jsonArray.single().jsonPrimitive.content)
        assertEquals(emptySet<String>(), flowStep(c, 6, "hideKeyboard").keys)
    }

    @Test fun `press hold scroll clear and hide ask to look and act on that app only and need no flags`() {
        val c = ok(
            macroOf(
                MacroStep.LongPress(video, "x"),
                MacroStep.ScrollTo(video, "y"),
                MacroStep.ClearField(video, ""),
                MacroStep.HideKeyboard(video),
            ),
        )
        assertEquals(listOf("device.ui.observe", "device.ui.act"), grants(c).map { it.id })
        grants(c).forEach { cap -> assertEquals(listOf(video), cap.scope!!["packages"]!!.jsonArray.map { it.jsonPrimitive.content }) }
        assertEquals("the phone's scroll-until makes its own swipes", false, flag(c, "allow_coordinates"))
        assertEquals(false, flag(c, "allow_global"))
    }

    @Test fun `checking the screen only looks so it asks for no right to tap`() {
        val c = ok(macroOf(MacroStep.Check(video, "Done"), MacroStep.Check(video, "Loading", absent = true)))
        assertEquals(listOf("device.ui.observe"), grants(c).map { it.id })
        assertEquals(listOf(video), grants(c).single().scope!!["packages"]!!.jsonArray.map { it.jsonPrimitive.content })
    }

    @Test fun `pressing and scrolling can be skipped when the element is missing but a check cannot`() {
        val c = ok(
            macroOf(
                MacroStep.LongPress(video, "x", optional = true),
                MacroStep.ScrollTo(video, "y", optional = true),
                MacroStep.LongPress(video, "x"),
                MacroStep.ScrollTo(video, "y"),
            ),
        )
        assertEquals("true", flowStep(c, 0, "longPressOn")["optional"]!!.jsonPrimitive.content)
        assertEquals("true", flowStep(c, 1, "scrollUntilVisible")["optional"]!!.jsonPrimitive.content)
        assertNull(flowStep(c, 2, "longPressOn")["optional"])
        assertNull(flowStep(c, 3, "scrollUntilVisible")["optional"])
        val check = ok(macroOf(MacroStep.Check(video, "x")))
        assertNull("a check that may fail would check nothing", flowStep(check, 0, "assertVisible")["optional"])
    }

    @Test fun `which one counts for the new steps too`() {
        val c = ok(macroOf(MacroStep.LongPress(video, "More", FindOptions(nth = 2)), MacroStep.Check(video, "More", FindOptions(nth = 3))))
        assertEquals(listOf(3), found(flowStep(c, 0, "longPressOn")))
        assertEquals("there is no third one, so that check would fail", emptyList<Int>(), found(flowStep(c, 1, "assertVisible")))
    }

    @Test fun `the new steps are checked with plain messages too`() {
        val p = MacroCompiler.validate(
            macroOf(
                MacroStep.LongPress("", " "),
                MacroStep.ScrollTo(video, "x", "sideways"),
                MacroStep.ScrollTo(video, " "),
                MacroStep.ClearField(video, ""),
                MacroStep.ClearField(video, "send message", FindOptions(by = FindBy.ID)),
                MacroStep.Check(video, " ", FindOptions(by = FindBy.DESCRIPTION)),
                MacroStep.Check(video, "x", FindOptions(nth = 0)),
                MacroStep.HideKeyboard(""),
            ),
        )
        assertTrue(p.any { it.contains("Step 1") && it.contains("needs an app") })
        assertTrue(p.any { it.contains("Step 1") && it.contains("the text of what to press and hold") })
        assertTrue(p.any { it.contains("Step 2") && it.contains("needs a direction") })
        assertTrue(p.any { it.contains("Step 3") && it.contains("the text to scroll to") })
        assertTrue("a blank field means the field you just tapped", p.none { it.contains("Step 4") })
        assertTrue(p.any { it.contains("Step 5") && it.contains("send_button") })
        assertTrue(p.any { it.contains("Step 6") && it.contains("the description to look for") })
        assertTrue(p.any { it.contains("Step 7") && it.contains("which one") })
        assertTrue(p.any { it.contains("Step 8") && it.contains("needs an app") })
    }

    @Test fun `the keys a macro offers are exactly the keys the flow runtime accepts and each reads as plain words`() {
        assertEquals(FlowParser.PRESS_KEYS, MacroSteps.KEYS.toSet())
        assertEquals(MacroSteps.KEYS.size, MacroSteps.KEYS.toSet().size)
        MacroSteps.KEYS.forEach { key ->
            assertTrue(key, '_' !in MacroSteps.keyLabel(key))
            val c = ok(macroOf(MacroStep.PressKey(video, key)))
            assertEquals(key, listOf("pressKey"), FlowParser.parse(c.flowJson).steps.map { it.command })
            assertEquals(key, key != "back", flag(c, "allow_global"))
        }
        assertEquals("Open the power menu", MacroSteps.keyLabel("power_dialog"))
    }

    // ---- INT-N4b: open a web link ----

    private val youtube = "com.google.android.youtube"

    private fun neededApps(c: CompiledMacro) =
        json(c.taskJson)["needs"]!!.jsonObject["apps"]!!.jsonArray.map { it.jsonObject["package"]!!.jsonPrimitive.content }

    @Test fun `a web link compiles to openLink with its address and its app and the real flow parser accepts it`() {
        val c = ok(
            macroOf(
                MacroStep.OpenLink("https://studio.youtube.com/"),
                MacroStep.OpenLink("https://www.youtube.com/shorts/abc", youtube),
            ),
        )
        assertEquals(listOf("openLink", "openLink"), FlowParser.parse(c.flowJson).steps.map { it.command })
        assertEquals(setOf("url"), flowStep(c, 0, "openLink").keys)
        assertEquals("https://studio.youtube.com/", flowStep(c, 0, "openLink")["url"]!!.jsonPrimitive.content)
        assertEquals(setOf("url", "package"), flowStep(c, 1, "openLink").keys)
        assertEquals(youtube, flowStep(c, 1, "openLink")["package"]!!.jsonPrimitive.content)
    }

    @Test fun `a link with no app asks to open links with no app listed and a link aimed at an app lists that app`() {
        val plain = ok(macroOf(MacroStep.OpenLink("https://example.com/a")))
        assertEquals(listOf("device.intent"), grants(plain).map { it.id })
        assertEquals(emptySet<String>(), grants(plain).single().scope!!.keys)
        assertEquals(emptyList<String>(), neededApps(plain))

        val aimed = ok(
            macroOf(
                MacroStep.OpenLink("https://a.example/", youtube),
                MacroStep.OpenLink("https://b.example/"),
                MacroStep.OpenLink("https://c.example/", youtube),
            ),
        )
        assertEquals(listOf("device.intent"), grants(aimed).map { it.id })
        assertEquals(listOf(youtube), grants(aimed).single().scope!!["packages"]!!.jsonArray.map { it.jsonPrimitive.content })
        assertEquals(listOf(youtube), neededApps(aimed))
    }

    @Test fun `opening a link needs the screen on and unlocked but no accessibility rights and no exclusive screen`() {
        val execution = json(ok(macroOf(MacroStep.OpenLink("https://example.com/"))).taskJson)["execution"]!!.jsonObject
        assertEquals("true", execution["needs_unlocked_screen"]!!.jsonPrimitive.content)
        assertEquals("false", execution["ui_exclusive"]!!.jsonPrimitive.content)
        val quiet = json(ok(macroOf(MacroStep.Log("x"))).taskJson)["execution"]!!.jsonObject
        assertEquals("a macro that never touches the screen does not need it", "false", quiet["needs_unlocked_screen"]!!.jsonPrimitive.content)
    }

    @Test fun `a value can be part of the address when the macro knows it and an unknown one is refused`() {
        val known = macroOf(MacroStep.OpenLink("https://example.com/watch?v={clip}"), inputs = listOf(NamedValue("clip", "abc")))
        assertEquals("https://example.com/watch?v=\${clip}", flowStep(ok(known), 0, "openLink")["url"]!!.jsonPrimitive.content)
        val unknown = MacroCompiler.validate(macroOf(MacroStep.OpenLink("https://example.com/{nope}")))
        assertTrue(unknown.any { it.contains("{nope}") && it.contains("not an input or a saved value") })
        val fromAnswer = macroOf(MacroStep.RunTask(tool, emptyList(), 60, "r"), MacroStep.OpenLink("{r.data.url}"))
        assertTrue("an address that is a value is checked by the phone when the step runs", MacroCompiler.validate(fromAnswer).isEmpty())
        assertEquals("\${env.r.data.url}", flowStep(ok(fromAnswer), 1, "openLink")["url"]!!.jsonPrimitive.content)
    }

    @Test fun `a web link is checked with plain messages`() {
        val p = MacroCompiler.validate(
            macroOf(
                MacroStep.OpenLink(" "),
                MacroStep.OpenLink("example.com/a"),
                MacroStep.OpenLink("ftp://example.com/a"),
                MacroStep.OpenLink("https://example.com/a b"),
                MacroStep.OpenLink("https://example.com/", "chrome"),
                MacroStep.OpenLink("HTTPS://Example.com/Fine", youtube),
            ),
        )
        assertTrue(p.any { it.contains("Step 1") && it.contains("needs the web address") })
        assertTrue(p.any { it.contains("Step 2") && it.contains("must start with https://") })
        assertTrue(p.any { it.contains("Step 3") && it.contains("must start with https://") })
        assertTrue(p.any { it.contains("Step 4") && it.contains("no spaces") })
        assertTrue(p.any { it.contains("Step 5") && it.contains("needs an app from the list, or no app at all") })
        assertTrue("an upper-case scheme with an app is fine", p.none { it.contains("Step 6") })
        p.forEach { assertTrue(it, !it.contains("package") && !it.contains("intent")) }
    }

    // ---- INT-N6c: wait for a notification ----

    private val gemini = "com.google.android.apps.bard"

    @Test fun `waiting for a notification compiles to waitForNotification with the app the words and the time and the real parser accepts it`() {
        val c = ok(
            macroOf(
                MacroStep.OpenApp(gemini),
                MacroStep.WaitNotification(gemini, "ready", 900),
                MacroStep.WaitNotification(gemini),
            ),
        )
        assertEquals(listOf("launchApp", "waitForNotification", "waitForNotification"), FlowParser.parse(c.flowJson).steps.map { it.command })
        assertEquals(setOf("package", "contains", "timeout"), flowStep(c, 1, "waitForNotification").keys)
        assertEquals(gemini, flowStep(c, 1, "waitForNotification")["package"]!!.jsonPrimitive.content)
        assertEquals("ready", flowStep(c, 1, "waitForNotification")["contains"]!!.jsonPrimitive.content)
        assertEquals(900, flowStep(c, 1, "waitForNotification")["timeout"]!!.jsonPrimitive.content.toInt())
        // no words: the key is left out; and there is never an `into`, so nothing a notification says is kept
        assertEquals(setOf("package", "timeout"), flowStep(c, 2, "waitForNotification").keys)
        assertEquals(300, flowStep(c, 2, "waitForNotification")["timeout"]!!.jsonPrimitive.content.toInt())
    }

    @Test fun `waiting for a notification asks to read the notifications of the apps it names and nothing else`() {
        val c = ok(
            macroOf(
                MacroStep.WaitNotification(gemini, "ready"),
                MacroStep.WaitNotification(youtube),
                MacroStep.WaitNotification(gemini, "done"),
            ),
        )
        assertEquals(listOf("device.notifications"), grants(c).map { it.id })
        assertEquals(listOf(gemini, youtube), grants(c).single().scope!!["packages"]!!.jsonArray.map { it.jsonPrimitive.content })
        assertEquals(listOf(gemini, youtube), neededApps(c))
        assertEquals("false", json(c.taskJson)["execution"]!!.jsonObject["ui_exclusive"]!!.jsonPrimitive.content)
    }

    @Test fun `a macro that types in an app and then waits for its notification asks for each right once`() {
        val c = ok(macroOf(MacroStep.OpenApp(gemini), MacroStep.TypeText(gemini, "", "hello"), MacroStep.WaitNotification(gemini, "ready")))
        assertEquals(listOf("device.app.launch", "device.ui.observe", "device.ui.act", "device.notifications"), grants(c).map { it.id })
        assertEquals(listOf(gemini), neededApps(c))
    }

    @Test fun `a notification wait lengthens the run limit by the wait but not the idle limit`() {
        val hour = ok(macroOf(MacroStep.WaitNotification(gemini, "", 3600)))
        assertEquals(65, execution(hour, "timeout_minutes"))
        assertEquals(120, execution(hour, "idle_timeout_seconds"))
        val both = ok(macroOf(MacroStep.RunTask(tool, emptyList(), 120, ""), MacroStep.WaitNotification(gemini, "", 600)))
        assertEquals(17, execution(both, "timeout_minutes"))
        assertEquals(240, execution(both, "idle_timeout_seconds"))
    }

    @Test fun `the words can come from a value the macro knows and an unknown one is refused`() {
        val known = macroOf(MacroStep.WaitNotification(gemini, "{topic} is ready"), inputs = listOf(NamedValue("topic", "cats")))
        assertEquals("\${topic} is ready", flowStep(ok(known), 0, "waitForNotification")["contains"]!!.jsonPrimitive.content)
        val unknown = MacroCompiler.validate(macroOf(MacroStep.WaitNotification(gemini, "{nope}")))
        assertTrue(unknown.any { it.contains("{nope}") && it.contains("not an input or a saved value") })
    }

    @Test fun `a notification wait is checked with plain messages`() {
        val p = MacroCompiler.validate(
            macroOf(
                MacroStep.WaitNotification("", "ready", 60),
                MacroStep.WaitNotification("gemini", "ready", 60),
                MacroStep.WaitNotification(gemini, "ready", 0),
                MacroStep.WaitNotification(gemini, "ready", 3601),
                MacroStep.WaitNotification(gemini, "", 3600),
            ),
        )
        assertTrue(p.any { it.contains("Step 1") && it.contains("needs an app: choose one from the list") })
        assertTrue(p.any { it.contains("Step 2") && it.contains("needs an app: choose one from the list") })
        assertTrue(p.any { it.contains("Step 3") && it.contains("between 1 and 3600 seconds") })
        assertTrue(p.any { it.contains("Step 4") && it.contains("between 1 and 3600 seconds") })
        assertTrue("an hour with no words is fine", p.none { it.contains("Step 5") })
        p.forEach { assertTrue(it, !it.contains("package") && !it.contains("regex")) }
    }

    // ---- INT-G1: the phone controls (clipboard, volume, ringer, flashlight, clearing an app's notifications) ----

    @Test fun `the phone controls compile to flow steps the real parser accepts with what the person chose`() {
        val c = ok(
            macroOf(
                MacroStep.CopyToClipboard("{topic} ideas"),
                MacroStep.ReadClipboard("pasted"),
                MacroStep.SetVolume("ring", 30),
                MacroStep.SetRinger("silent"),
                MacroStep.Flashlight(false),
                MacroStep.ClearNotifications(gemini),
                MacroStep.Log("got {pasted}"),
                inputs = listOf(NamedValue("topic", "cats")),
            ),
        )
        assertEquals(
            listOf("setClipboard", "getClipboard", "setVolume", "setRinger", "flashlight", "clearNotifications", "log"),
            FlowParser.parse(c.flowJson).steps.map { it.command },
        )
        assertEquals("\${topic} ideas", flowStep(c, 0, "setClipboard")["text"]!!.jsonPrimitive.content)
        assertEquals("pasted", flowStep(c, 1, "getClipboard")["into"]!!.jsonPrimitive.content)
        assertEquals("ring", flowStep(c, 2, "setVolume")["stream"]!!.jsonPrimitive.content)
        assertEquals(30, flowStep(c, 2, "setVolume")["percent"]!!.jsonPrimitive.content.toInt())
        assertEquals("silent", flowStep(c, 3, "setRinger")["mode"]!!.jsonPrimitive.content)
        assertEquals("false", flowStep(c, 4, "flashlight")["on"]!!.jsonPrimitive.content)
        assertEquals(gemini, flowStep(c, 5, "clearNotifications")["package"]!!.jsonPrimitive.content)
        // what the clipboard step kept can be used by a later step
        assertEquals("got \${pasted}", flowStep(c, 6, "log")["message"]!!.jsonPrimitive.content)
    }

    @Test fun `the phone controls ask for the rights they use, each once, and name no app unless they clear one`() {
        val write = ok(macroOf(MacroStep.CopyToClipboard("hello"), MacroStep.CopyToClipboard("again")))
        assertEquals(listOf("device.clipboard"), grants(write).map { it.id })
        assertTrue(grants(write).single().scope!!.isEmpty())
        assertEquals(listOf("device.ime"), grants(ok(macroOf(MacroStep.ReadClipboard("pasted")))).map { it.id })
        val sound = ok(macroOf(MacroStep.SetVolume(), MacroStep.SetRinger("normal"), MacroStep.Flashlight()))
        assertEquals(listOf("device.audio"), grants(sound).map { it.id })
        assertTrue(neededApps(sound).isEmpty())
        assertEquals("false", json(sound.taskJson)["execution"]!!.jsonObject["ui_exclusive"]!!.jsonPrimitive.content)
        // clearing needs to see the app's notifications, so it shares the grant a notification wait uses
        val clear = ok(macroOf(MacroStep.ClearNotifications(gemini), MacroStep.WaitNotification(youtube), MacroStep.ClearNotifications(gemini)))
        assertEquals(listOf("device.notifications"), grants(clear).map { it.id })
        assertEquals(listOf(gemini, youtube), grants(clear).single().scope!!["packages"]!!.jsonArray.map { it.jsonPrimitive.content })
        assertEquals(listOf(gemini, youtube), neededApps(clear))
        // the new rights come after the old ones, in a fixed order
        val all = ok(
            macroOf(
                MacroStep.OpenApp(gemini), MacroStep.CopyToClipboard("a"), MacroStep.ReadClipboard("b"), MacroStep.Flashlight(),
                MacroStep.RunTask(tool, emptyList(), 60, ""), MacroStep.Notify("t", "x"),
            ),
        )
        assertEquals(
            listOf("device.app.launch", "notify.post", "tasks.run", "device.clipboard", "device.ime", "device.audio"),
            grants(all).map { it.id },
        )
    }

    @Test fun `a clipboard step that is refused names the problem in plain words`() {
        val p = MacroCompiler.validate(
            macroOf(
                MacroStep.CopyToClipboard(""),
                MacroStep.CopyToClipboard("{nope}"),
                MacroStep.ReadClipboard(""),
                MacroStep.ReadClipboard("1st"),
                MacroStep.ReadClipboard("saved"),
                MacroStep.ReadClipboard("saved"),
            ),
        )
        assertTrue(p.any { it.contains("Step 1 (") && it.contains("needs the text to copy") })
        assertTrue(p.any { it.contains("Step 2 (") && it.contains("{nope}") && it.contains("not an input or a saved value") })
        assertTrue(p.any { it.contains("Step 3 (") && it.contains("needs a name of letters") })
        assertTrue(p.any { it.contains("Step 4 (") && it.contains("needs a name of letters") })
        assertTrue("the first use of a name is fine", p.none { it.contains("Step 5 (") })
        assertTrue(p.any { it.contains("Step 6 (") && it.contains("saves the clipboard as saved, which is already used") })
        p.forEach { assertTrue(it, !it.contains("package") && !it.contains("regex")) }
    }

    @Test fun `a sound step or a clear step that is refused names the problem in plain words`() {
        val p = MacroCompiler.validate(
            macroOf(
                MacroStep.SetVolume("speaker", 50),
                MacroStep.SetVolume("music", 101),
                MacroStep.SetVolume("alarm", -1),
                MacroStep.SetVolume("music", 0),
                MacroStep.SetVolume("ring", 100),
                MacroStep.SetRinger("loud"),
                MacroStep.SetRinger("normal"),
                MacroStep.ClearNotifications(""),
                MacroStep.ClearNotifications("gemini"),
                MacroStep.ClearNotifications(gemini),
            ),
        )
        assertTrue(p.any { it.contains("Step 1 (") && it.contains("needs a volume to set") })
        assertTrue(p.any { it.contains("Step 2 (") && it.contains("between 0 and 100") })
        assertTrue(p.any { it.contains("Step 3 (") && it.contains("between 0 and 100") })
        assertTrue("0 and 100 are both allowed", p.none { it.contains("Step 4 (") || it.contains("Step 5 (") })
        assertTrue(p.any { it.contains("Step 6 (") && it.contains("needs a mode") })
        assertTrue(p.none { it.contains("Step 7 (") })
        assertTrue(p.any { it.contains("Step 8 (") && it.contains("needs an app: choose one from the list") })
        assertTrue(p.any { it.contains("Step 9 (") && it.contains("needs an app: choose one from the list") })
        assertTrue(p.none { it.contains("Step 10 (") })
        p.forEach { assertTrue(it, !it.contains("package") && !it.contains("regex")) }
    }

    // ---- INT-G2: the media buttons (play, pause, next, previous, stop) ----

    @Test fun `a media button step compiles to a flow step the real parser accepts and asks only for the audio right`() {
        val c = ok(macroOf(MacroStep.MediaKey("pause"), MacroStep.MediaKey("next"), MacroStep.MediaKey("play_pause")))
        assertEquals(listOf("mediaKey", "mediaKey", "mediaKey"), FlowParser.parse(c.flowJson).steps.map { it.command })
        assertEquals("pause", flowStep(c, 0, "mediaKey")["key"]!!.jsonPrimitive.content)
        assertEquals("next", flowStep(c, 1, "mediaKey")["key"]!!.jsonPrimitive.content)
        assertEquals("play_pause", flowStep(c, 2, "mediaKey")["key"]!!.jsonPrimitive.content)
        assertEquals(listOf("device.audio"), grants(c).map { it.id })
        assertTrue(neededApps(c).isEmpty())
        assertEquals(MacroSteps.MEDIA_KEYS.toSet(), setOf("pause", "play", "next", "previous", "stop", "play_pause"))
    }

    @Test fun `a media button step that is refused names the problem in plain words`() {
        val p = MacroCompiler.validate(macroOf(MacroStep.MediaKey("rewind"), MacroStep.MediaKey(""), MacroStep.MediaKey("stop")))
        assertTrue(p.any { it.contains("Step 1 (") && it.contains("needs a button") })
        assertTrue(p.any { it.contains("Step 2 (") && it.contains("needs a button") })
        assertTrue(p.none { it.contains("Step 3 (") })
        p.forEach { assertTrue(it, !it.contains("package") && !it.contains("regex")) }
    }

    // ---- INT-M1: swipes and spots ----

    private fun values(body: JsonObject, vararg keys: String) = keys.map { body.getValue(it).jsonPrimitive.content }

    @Test fun `a swipe compiles to shares of the screen with its time and asks only for the swipe flag`() {
        val c = ok(macroOf(MacroStep.Swipe(video, Spot(85, 50), Spot(15, 50), 600), MacroStep.Swipe(video)))
        assertEquals(listOf("swipe", "swipe"), FlowParser.parse(c.flowJson).steps.map { it.command })
        assertEquals(listOf("85%", "50%", "15%", "50%", "600"), values(flowStep(c, 0, "swipe"), "x1", "y1", "x2", "y2", "duration"))
        // a new swipe is the ready-made scroll down
        assertEquals(listOf("50%", "70%", "50%", "30%", "300"), values(flowStep(c, 1, "swipe"), "x1", "y1", "x2", "y2", "duration"))
        assertEquals(true, flag(c, "allow_coordinates"))
        assertEquals(false, flag(c, "allow_global"))
        assertEquals(listOf("device.ui.observe", "device.ui.act"), grants(c).map { it.id })
        assertEquals(listOf(video), actScope(c).getValue("packages").jsonArray.map { it.jsonPrimitive.content })
    }

    @Test fun `tap a spot is a swipe that does not move, longer for a hold and made twice for a double tap`() {
        val c = ok(
            macroOf(
                MacroStep.TapSpot(video, Spot(25, 90)),
                MacroStep.TapSpot(video, Spot(0, 100), "hold", 1500),
                MacroStep.TapSpot(video, Spot(60, 40), "double"),
            ),
        )
        assertEquals(listOf("swipe", "swipe", "repeat"), FlowParser.parse(c.flowJson).steps.map { it.command })
        assertEquals(listOf("25%", "90%", "25%", "90%", "60"), values(flowStep(c, 0, "swipe"), "x1", "y1", "x2", "y2", "duration"))
        assertEquals(listOf("0%", "100%", "0%", "100%", "1500"), values(flowStep(c, 1, "swipe"), "x1", "y1", "x2", "y2", "duration"))
        val twice = flowStep(c, 2, "repeat")
        assertEquals("2", twice.getValue("times").jsonPrimitive.content)
        val inner = twice.getValue("steps").jsonArray.single().jsonObject.getValue("swipe").jsonObject
        assertEquals(listOf("60%", "40%", "60%", "40%", "60"), values(inner, "x1", "y1", "x2", "y2", "duration"))
        assertEquals(true, flag(c, "allow_coordinates"))
    }

    @Test fun `a swipe or a spot that is refused names the problem in plain words`() {
        val p = MacroCompiler.validate(
            macroOf(
                MacroStep.Swipe(""),
                MacroStep.Swipe(video, Spot(50, 101), Spot(50, 30)),
                MacroStep.Swipe(video, Spot(40, 40), Spot(40, 40)),
                MacroStep.Swipe(video, millis = 49),
                MacroStep.TapSpot(video, Spot(-1, 50)),
                MacroStep.TapSpot(video, how = "triple"),
                MacroStep.TapSpot(video, how = "hold", holdMillis = 199),
                MacroStep.TapSpot(video, how = "tap", holdMillis = 0),
                MacroStep.Swipe(video, millis = 10_000),
            ),
        )
        assertTrue(p.any { it.contains("Step 1 (") && it.contains("needs an app: choose one from the list") })
        assertTrue(p.any { it.contains("Step 2 (") && it.contains("from 0 to 100") })
        assertTrue(p.any { it.contains("Step 3 (") && it.contains("needs two different points") })
        assertTrue(p.any { it.contains("Step 4 (") && it.contains("from 50 to 10000 milliseconds") })
        assertTrue(p.any { it.contains("Step 5 (") && it.contains("from 0 to 100") })
        assertTrue(p.any { it.contains("Step 6 (") && it.contains("needs what to do there") })
        assertTrue(p.any { it.contains("Step 7 (") && it.contains("hold for 200 to 10000 milliseconds") })
        // the hold time counts for a hold only, and the longest swipe is allowed
        assertTrue(p.none { it.contains("Step 8 (") || it.contains("Step 9 (") })
        p.forEach { assertTrue(it, !it.contains("package") && !it.contains("regex")) }
    }

    private fun repoRoot(): java.io.File {
        var dir: java.io.File? = java.io.File(System.getProperty("user.dir")).absoluteFile
        while (dir != null) { if (java.io.File(dir, "schemas/trigger-rule.schema.json").exists()) return dir; dir = dir.parentFile }
        error("repo root not found")
    }
}
