package app.autohost.capabilities.files

import app.autohost.core.broker.CallContext
import app.autohost.core.model.Envelope
import app.autohost.core.model.ErrorCode
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

private const val TREE = "content://tree/one"

private val GRANTED: Map<String, JsonObject> = mapOf(
    "files.shared" to buildJsonObject {
        put("trees", buildJsonArray { add(JsonPrimitive(TREE)) })
    },
)

private fun contextWith(grants: Map<String, JsonObject>) =
    CallContext(runId = "r", taskId = "t", profileId = null, grants = grants, nowMs = 0L)

/** Calls one files.shared method on the granted tree (or on [treeUri]) the way a script would. */
private fun call(
    system: FilesSharedProvider.System,
    method: String,
    treeUri: String = TREE,
    build: JsonObjectBuilder.() -> Unit,
): Envelope = runBlocking {
    FilesSharedProvider(system).invoke(contextWith(GRANTED), method, buildJsonObject {
        put("tree", treeUri)
        build()
    })
}

private fun pathsOf(vararg names: String) = buildJsonArray { names.forEach { add(JsonPrimitive(it)) } }

private fun Envelope.code(): String? = error?.code

private fun Envelope.field(name: String): String = (result as JsonObject)[name]!!.jsonPrimitive.content

/** An archive holding the given entries; a name that ends in a slash, or a null body, makes a folder entry. */
private fun zipOf(entries: List<Pair<String, String?>>): ByteArray {
    val out = ByteArrayOutputStream()
    ZipOutputStream(out).use { zip ->
        for ((name, body) in entries) {
            zip.putNextEntry(ZipEntry(name))
            if (body != null) zip.write(body.toByteArray())
            zip.closeEntry()
        }
    }
    return out.toByteArray()
}

private fun namesIn(archive: ByteArray): List<String> {
    val names = ArrayList<String>()
    ZipInputStream(ByteArrayInputStream(archive)).use { zip ->
        var entry = zip.nextEntry
        while (entry != null) {
            names.add(entry.name)
            entry = zip.nextEntry
        }
    }
    return names
}

/** A whole tree in memory: files by path and folders by path (the root is not stored). */
private class MemoryTree : FilesSharedProvider.System {
    val files = LinkedHashMap<String, ByteArray>()
    val folders = LinkedHashSet<String>()
    var refuseDeletes = false
    var breakWrites = false

    private fun key(segments: List<String>) = segments.joinToString("/")

    private fun folderExists(segments: List<String>) = segments.isEmpty() || key(segments) in folders

    fun add(path: String, text: String) {
        files[path] = text.toByteArray()
    }

    fun text(path: String): String? = files[path]?.toString(Charsets.UTF_8)

    override fun listChildren(treeUri: String, segments: List<String>): List<FilesSharedProvider.System.Entry>? {
        if (!folderExists(segments)) return null
        val prefix = if (segments.isEmpty()) "" else key(segments) + "/"
        val rows = ArrayList<FilesSharedProvider.System.Entry>()
        for (folder in folders) {
            if (folder.startsWith(prefix) && !folder.removePrefix(prefix).contains('/')) {
                rows.add(FilesSharedProvider.System.Entry(folder.removePrefix(prefix), true, 0L))
            }
        }
        for ((path, bytes) in files) {
            if (path.startsWith(prefix) && !path.removePrefix(prefix).contains('/')) {
                rows.add(FilesSharedProvider.System.Entry(path.removePrefix(prefix), false, bytes.size.toLong()))
            }
        }
        return rows
    }

    override fun read(treeUri: String, segments: List<String>): ByteArray? = files[key(segments)]

    override fun write(treeUri: String, segments: List<String>, bytes: ByteArray): Boolean {
        if (!folderExists(segments.dropLast(1))) return false
        files[key(segments)] = bytes
        return true
    }

    override fun delete(treeUri: String, segments: List<String>): Boolean {
        if (refuseDeletes) return false
        val path = key(segments)
        if (files.remove(path) != null) return true
        if (path !in folders) return false
        folders.removeAll { it == path || it.startsWith("$path/") }
        files.keys.removeAll { it.startsWith("$path/") }
        return true
    }

    override fun openRead(treeUri: String, segments: List<String>): InputStream? =
        files[key(segments)]?.let { ByteArrayInputStream(it) }

    override fun openWrite(treeUri: String, segments: List<String>): OutputStream? {
        if (segments.isEmpty() || !folderExists(segments.dropLast(1))) return null
        val path = key(segments)
        val broken = breakWrites
        return object : ByteArrayOutputStream() {
            override fun write(b: ByteArray, off: Int, len: Int) {
                if (broken) throw IOException("disk full")
                super.write(b, off, len)
            }

            override fun close() {
                super.close()
                files[path] = toByteArray()
            }
        }
    }

    override fun createDirectory(treeUri: String, parent: List<String>, name: String): Boolean {
        if (!folderExists(parent)) return false
        folders.add(key(parent + name))
        return true
    }

    override fun mediaList(mediaType: String, limit: Int) = emptyList<FilesSharedProvider.System.MediaRow>()

    override fun mediaRead(id: String): ByteArray? = null

    override fun mediaWrite(name: String, bytes: ByteArray, mediaType: String): String? = null

    override fun mediaDelete(id: String): Boolean = false

    override fun hasMediaReadPermission() = true
}

/** INT-G4: make a folder, copy, move, zip and unzip through the provider, over an in-memory tree. */
class SharedFileOpsTest {

    @Test
    fun `mkdir makes the folder and its parents and says so only the first time`() {
        val tree = MemoryTree()
        val first = call(tree, "mkdir") { put("path", "a/b/c") }
        assertTrue(first.ok)
        assertEquals("true", first.field("created"))
        assertEquals(setOf("a", "a/b", "a/b/c"), tree.folders)
        val again = call(tree, "mkdir") { put("path", "a/b") }
        assertTrue(again.ok)
        assertEquals("false", again.field("created"))
    }

    @Test
    fun `mkdir refuses an empty path and a file in the way`() {
        val tree = MemoryTree()
        tree.add("a", "i am a file")
        assertEquals(ErrorCode.INVALID_ARGS.name, call(tree, "mkdir") { put("path", "") }.code())
        assertEquals(ErrorCode.CAPABILITY_UNAVAILABLE.name, call(tree, "mkdir") { put("path", "a/b") }.code())
        assertFalse(tree.folders.contains("a/b"))
    }

    @Test
    fun `copy streams a file to a new place and makes the folder it needs`() {
        val tree = MemoryTree()
        tree.add("a.txt", "hello")
        val done = call(tree, "copy") {
            put("path", "a.txt")
            put("to", "out/b.txt")
        }
        assertTrue(done.ok)
        assertEquals("5", done.field("copied"))
        assertEquals("hello", tree.text("out/b.txt"))
        assertEquals("hello", tree.text("a.txt"))
        assertTrue(tree.folders.contains("out"))
    }

    @Test
    fun `copy refuses to replace a file unless overwrite is true`() {
        val tree = MemoryTree()
        tree.add("a.txt", "new")
        tree.add("b.txt", "old")
        val refused = call(tree, "copy") {
            put("path", "a.txt")
            put("to", "b.txt")
        }
        assertEquals(ErrorCode.INVALID_ARGS.name, refused.code())
        assertEquals("old", tree.text("b.txt"))
        val replaced = call(tree, "copy") {
            put("path", "a.txt")
            put("to", "b.txt")
            put("overwrite", true)
        }
        assertTrue(replaced.ok)
        assertEquals("new", tree.text("b.txt"))
    }

    @Test
    fun `copy refuses a folder and a missing file and the same file and a folder in the way`() {
        val tree = MemoryTree()
        tree.add("a.txt", "x")
        tree.folders.add("docs")
        tree.folders.add("dest")
        assertEquals(
            ErrorCode.NOT_FOUND.name,
            call(tree, "copy") { put("path", "missing.txt"); put("to", "z.txt") }.code(),
        )
        assertEquals(
            ErrorCode.INVALID_ARGS.name,
            call(tree, "copy") { put("path", "docs"); put("to", "z.txt") }.code(),
        )
        assertEquals(
            ErrorCode.INVALID_ARGS.name,
            call(tree, "copy") { put("path", "a.txt"); put("to", "a.txt") }.code(),
        )
        assertEquals(
            ErrorCode.INVALID_ARGS.name,
            call(tree, "copy") { put("path", "a.txt"); put("to", "dest") }.code(),
        )
        assertEquals(ErrorCode.INVALID_ARGS.name, call(tree, "copy") { put("path", "a.txt") }.code())
    }

    @Test
    fun `move copies the file and then removes the original`() {
        val tree = MemoryTree()
        tree.add("a.txt", "hello")
        val moved = call(tree, "move") {
            put("path", "a.txt")
            put("to", "sub/a.txt")
        }
        assertTrue(moved.ok)
        assertEquals("true", moved.field("moved"))
        assertEquals("hello", tree.text("sub/a.txt"))
        assertEquals(null, tree.text("a.txt"))
    }

    @Test
    fun `a move that cannot remove the original says so and keeps both`() {
        val tree = MemoryTree()
        tree.add("a.txt", "hello")
        tree.refuseDeletes = true
        val result = call(tree, "move") {
            put("path", "a.txt")
            put("to", "b.txt")
        }
        assertEquals(ErrorCode.CAPABILITY_UNAVAILABLE.name, result.code())
        assertEquals("hello", tree.text("a.txt"))
        assertEquals("hello", tree.text("b.txt"))
    }

    @Test
    fun `a copy that breaks part way leaves no half file`() {
        val tree = MemoryTree()
        tree.add("a.txt", "hello")
        tree.breakWrites = true
        val result = call(tree, "copy") {
            put("path", "a.txt")
            put("to", "b.txt")
        }
        assertEquals(ErrorCode.CAPABILITY_UNAVAILABLE.name, result.code())
        assertFalse(tree.files.containsKey("b.txt"))
        assertEquals("hello", tree.text("a.txt"))
    }

    @Test
    fun `zip packs files and folders and unzip gives them back`() {
        val tree = MemoryTree()
        tree.add("docs/a.txt", "A")
        tree.add("docs/sub/b.txt", "B")
        tree.add("c.txt", "C")
        tree.folders.addAll(listOf("docs", "docs/sub", "docs/empty"))
        val zipped = call(tree, "zip") {
            put("paths", pathsOf("docs", "c.txt"))
            put("to", "out/pack.zip")
        }
        assertTrue(zipped.ok)
        assertEquals("3", zipped.field("files"))
        assertEquals("3", zipped.field("bytes"))
        assertEquals(
            setOf("docs/", "docs/a.txt", "docs/sub/", "docs/sub/b.txt", "docs/empty/", "c.txt"),
            namesIn(tree.files["out/pack.zip"]!!).toSet(),
        )
        val unzipped = call(tree, "unzip") {
            put("path", "out/pack.zip")
            put("to", "restored")
        }
        assertTrue(unzipped.ok)
        assertEquals("3", unzipped.field("files"))
        assertEquals("A", tree.text("restored/docs/a.txt"))
        assertEquals("B", tree.text("restored/docs/sub/b.txt"))
        assertEquals("C", tree.text("restored/c.txt"))
        assertTrue(tree.folders.contains("restored/docs/empty"))
    }

    @Test
    fun `zip refuses a missing item and two items with one name and an archive inside its own source`() {
        val tree = MemoryTree()
        tree.add("a/x.txt", "1")
        tree.add("b/x.txt", "2")
        tree.folders.addAll(listOf("a", "b"))
        assertEquals(
            ErrorCode.NOT_FOUND.name,
            call(tree, "zip") { put("paths", pathsOf("nothing.txt")); put("to", "o.zip") }.code(),
        )
        assertEquals(
            ErrorCode.INVALID_ARGS.name,
            call(tree, "zip") { put("paths", pathsOf("a/x.txt", "b/x.txt")); put("to", "o.zip") }.code(),
        )
        assertEquals(
            ErrorCode.INVALID_ARGS.name,
            call(tree, "zip") { put("paths", pathsOf("a")); put("to", "a/inside.zip") }.code(),
        )
        assertEquals(
            ErrorCode.INVALID_ARGS.name,
            call(tree, "zip") { put("paths", pathsOf("a/x.txt")); put("to", "a/x.txt") }.code(),
        )
        assertEquals(
            ErrorCode.INVALID_ARGS.name,
            call(tree, "zip") { put("paths", pathsOf()); put("to", "o.zip") }.code(),
        )
        assertFalse(tree.files.containsKey("o.zip"))
    }

    @Test
    fun `zip and unzip refuse to replace a file unless overwrite is true`() {
        val tree = MemoryTree()
        tree.add("a.txt", "A")
        tree.add("old.zip", "not really a zip")
        val refused = call(tree, "zip") {
            put("paths", pathsOf("a.txt"))
            put("to", "old.zip")
        }
        assertEquals(ErrorCode.INVALID_ARGS.name, refused.code())
        assertEquals("not really a zip", tree.text("old.zip"))
        val zipped = call(tree, "zip") {
            put("paths", pathsOf("a.txt"))
            put("to", "old.zip")
            put("overwrite", true)
        }
        assertTrue(zipped.ok)

        tree.add("dest/a.txt", "keep")
        tree.folders.add("dest")
        val kept = call(tree, "unzip") {
            put("path", "old.zip")
            put("to", "dest")
        }
        assertEquals(ErrorCode.INVALID_ARGS.name, kept.code())
        assertEquals("keep", tree.text("dest/a.txt"))
        val replaced = call(tree, "unzip") {
            put("path", "old.zip")
            put("to", "dest")
            put("overwrite", true)
        }
        assertTrue(replaced.ok)
        assertEquals("A", tree.text("dest/a.txt"))
    }

    @Test
    fun `unzip refuses an entry that points outside the folder and writes nothing`() {
        val tree = MemoryTree()
        tree.files["evil.zip"] = zipOf(listOf("ok.txt" to "fine", "../evil.txt" to "bad"))
        val result = call(tree, "unzip") {
            put("path", "evil.zip")
            put("to", "dest")
        }
        assertEquals(ErrorCode.INVALID_ARGS.name, result.code())
        assertEquals(setOf("evil.zip"), tree.files.keys)
        assertTrue(tree.folders.isEmpty())
    }

    @Test
    fun `unzip refuses absolute and backslash and drive and parent names`() {
        for (name in listOf("/abs.txt", "a\\b.txt", "C:/x.txt", "a/../../b.txt", "./../c.txt")) {
            val tree = MemoryTree()
            tree.files["bad.zip"] = zipOf(listOf(name to "x"))
            val result = call(tree, "unzip") {
                put("path", "bad.zip")
                put("to", "dest")
            }
            assertEquals(name, ErrorCode.INVALID_ARGS.name, result.code())
            assertEquals(name, setOf("bad.zip"), tree.files.keys)
        }
    }

    @Test
    fun `unzip refuses a name used as both a file and a folder`() {
        val clashing = listOf(
            listOf("a" to "file", "a/b.txt" to "inner"),
            listOf("a/b.txt" to "inner", "a" to "file"),
            listOf("a" to "file", "a/" to null),
        )
        for (entries in clashing) {
            val tree = MemoryTree()
            tree.files["clash.zip"] = zipOf(entries)
            val result = call(tree, "unzip") {
                put("path", "clash.zip")
                put("to", "dest")
            }
            assertEquals(entries.toString(), ErrorCode.INVALID_ARGS.name, result.code())
            assertEquals(entries.toString(), setOf("clash.zip"), tree.files.keys)
        }
    }

    @Test
    fun `unzip refuses when a file sits where a folder must go and writes nothing`() {
        val tree = MemoryTree()
        tree.files["pack.zip"] = zipOf(listOf("docs/a.txt" to "A", "docs/b.txt" to "B"))
        tree.add("dest", "i am a file, not a folder")
        tree.add("other/docs", "i am a file where the archive needs a folder")
        tree.folders.add("other")
        val intoFile = call(tree, "unzip") {
            put("path", "pack.zip")
            put("to", "dest")
        }
        assertEquals(ErrorCode.INVALID_ARGS.name, intoFile.code())
        val overFolder = call(tree, "unzip") {
            put("path", "pack.zip")
            put("to", "other")
            put("overwrite", true)
        }
        assertEquals(ErrorCode.INVALID_ARGS.name, overFolder.code())
        assertEquals("i am a file where the archive needs a folder", tree.text("other/docs"))
        assertEquals(setOf("pack.zip", "dest", "other/docs"), tree.files.keys)
        assertEquals(setOf("other"), tree.folders)
    }

    @Test
    fun `unzip refuses something that is not a zip`() {
        val tree = MemoryTree()
        tree.add("note.zip", "this is plain text and not a zip")
        tree.files["empty.zip"] = ByteArray(0)
        assertEquals(
            ErrorCode.INVALID_ARGS.name,
            call(tree, "unzip") { put("path", "note.zip"); put("to", "dest") }.code(),
        )
        assertEquals(
            ErrorCode.INVALID_ARGS.name,
            call(tree, "unzip") { put("path", "empty.zip"); put("to", "dest") }.code(),
        )
        assertEquals(
            ErrorCode.NOT_FOUND.name,
            call(tree, "unzip") { put("path", "gone.zip"); put("to", "dest") }.code(),
        )
    }

    @Test
    fun `paths that leave the tree and trees that are not granted are scope violations`() {
        val tree = MemoryTree()
        tree.add("a.txt", "x")
        val escapes = listOf(
            call(tree, "copy") { put("path", "a.txt"); put("to", "../x.txt") },
            call(tree, "move") { put("path", "a.txt"); put("to", "/x.txt") },
            call(tree, "zip") { put("paths", pathsOf("../a.txt")); put("to", "o.zip") },
            call(tree, "zip") { put("paths", pathsOf("a.txt")); put("to", "../o.zip") },
            call(tree, "unzip") { put("path", "a.zip"); put("to", "../out") },
            call(tree, "mkdir") { put("path", "../x") },
        )
        for (result in escapes) assertEquals(ErrorCode.SCOPE_VIOLATION.name, result.code())

        for (method in listOf("mkdir", "copy", "move", "zip", "unzip")) {
            val result = call(tree, method, treeUri = "content://tree/other") {
                put("path", "a")
                put("to", "b")
                put("paths", pathsOf("a"))
            }
            assertEquals(method, ErrorCode.SCOPE_VIOLATION.name, result.code())
            assertEquals(method, "PICK_FOLDER", result.error?.fixAction)
        }

        val noGrant = runBlocking {
            FilesSharedProvider(tree).invoke(contextWith(emptyMap()), "mkdir", buildJsonObject {
                put("tree", TREE)
                put("path", "x")
            })
        }
        assertEquals(ErrorCode.PERMISSION_DENIED.name, noGrant.code())
        assertTrue(tree.folders.isEmpty())
    }

    @Test
    fun `the five new methods ask for the files shared permission`() {
        val provider = FilesSharedProvider(MemoryTree())
        for (method in listOf("mkdir", "copy", "move", "zip", "unzip")) {
            assertEquals(method, "files.shared", provider.permissionFor(method, buildJsonObject { }))
        }
    }
}

/** INT-G4: the caps, tried with small numbers so the tests stay fast. */
class SharedFileLimitsTest {

    @Test
    fun `unzip counts the bytes it really unpacks`() {
        val tree = MemoryTree()
        tree.files["big.zip"] = zipOf(listOf("zeros.bin" to "0".repeat(5_000)))
        tree.files["two.zip"] = zipOf(listOf("a.bin" to "0".repeat(600), "b.bin" to "0".repeat(600)))
        val ops = SharedFileOps(tree, maxBytes = 1_000L)
        assertEquals(
            ErrorCode.INVALID_ARGS.name,
            ops.unzip(TREE, listOf("big.zip"), listOf("dest"), false).code(),
        )
        assertEquals(
            ErrorCode.INVALID_ARGS.name,
            ops.unzip(TREE, listOf("two.zip"), listOf("dest"), false).code(),
        )
        assertEquals(setOf("big.zip", "two.zip"), tree.files.keys)
        assertTrue(tree.folders.isEmpty())
    }

    @Test
    fun `unzip stops at the entry cap and writes nothing`() {
        val tree = MemoryTree()
        tree.files["many.zip"] = zipOf((1..6).map { "f$it.txt" to "x" })
        val ops = SharedFileOps(tree, maxEntries = 5)
        assertEquals(
            ErrorCode.INVALID_ARGS.name,
            ops.unzip(TREE, listOf("many.zip"), listOf("dest"), false).code(),
        )
        assertEquals(setOf("many.zip"), tree.files.keys)
        assertTrue(tree.folders.isEmpty())
    }

    @Test
    fun `zip stops at the byte cap before it reads anything`() {
        val tree = MemoryTree()
        tree.files["a.bin"] = ByteArray(600)
        tree.files["b.bin"] = ByteArray(600)
        val ops = SharedFileOps(tree, maxBytes = 1_000L)
        val result = ops.zip(TREE, listOf(listOf("a.bin"), listOf("b.bin")), listOf("o.zip"), false)
        assertEquals(ErrorCode.INVALID_ARGS.name, result.code())
        assertFalse(tree.files.containsKey("o.zip"))
    }

    @Test
    fun `zip stops at the entry cap`() {
        val tree = MemoryTree()
        for (n in 1..6) tree.files["f$n.txt"] = ByteArray(1)
        val ops = SharedFileOps(tree, maxEntries = 5)
        val result = ops.zip(TREE, (1..6).map { listOf("f$it.txt") }, listOf("o.zip"), false)
        assertEquals(ErrorCode.INVALID_ARGS.name, result.code())
        assertFalse(tree.files.containsKey("o.zip"))
    }
}

/** INT-G4: where an archive entry may land. */
class ArchiveEntryNamesTest {

    @Test
    fun `entry names stay inside the folder they are unpacked into`() {
        assertEquals(listOf("a", "b.txt"), SharedFilesPolicy.archiveEntry("a/b.txt"))
        assertEquals(listOf("a", "b"), SharedFilesPolicy.archiveEntry("a/b/"))
        assertEquals(listOf("a"), SharedFilesPolicy.archiveEntry("./a"))
        assertEquals(emptyList<String>(), SharedFilesPolicy.archiveEntry("./"))
        assertEquals(null, SharedFilesPolicy.archiveEntry("/"))
        assertEquals(null, SharedFilesPolicy.archiveEntry("/etc/passwd"))
        assertEquals(null, SharedFilesPolicy.archiveEntry("../x"))
        assertEquals(null, SharedFilesPolicy.archiveEntry("a/../../x"))
        assertEquals(null, SharedFilesPolicy.archiveEntry("a\\b"))
        assertEquals(null, SharedFilesPolicy.archiveEntry("C:/x"))
        assertEquals(null, SharedFilesPolicy.archiveEntry("a/" + "x".repeat(300)))
    }
}
