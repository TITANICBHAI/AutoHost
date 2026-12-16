package app.autohost.capabilities.files

import app.autohost.core.model.Envelope
import app.autohost.core.model.ErrorCode
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * INT-G4: make a folder, copy, move, zip and unzip inside ONE granted `files.shared` tree (ADR-111).
 *
 * Everything goes through the [FilesSharedProvider.System] seam, so it is JVM-testable. Bytes are streamed (only a
 * small buffer is held), they never go to the Python worker and they never leave the tree.
 *
 * - Nothing is written outside the tree: every path has already passed [SharedFilesPolicy.safeRelative], and the
 *   name of every archive entry goes through [SharedFilesPolicy.archiveEntry].
 * - An archive is untrusted. Unzip reads it once without writing anything (names, repeated names, the entry cap and
 *   the byte cap, counted from the bytes it really unpacks and never from the sizes it claims) and only then
 *   unpacks it, so an archive that is refused leaves nothing behind.
 * - Nothing is replaced unless the caller passed overwrite=true.
 */
internal class SharedFileOps(
    private val system: FilesSharedProvider.System,
    private val maxBytes: Long = SharedFilesPolicy.MAX_ARCHIVE_BYTES,
    private val maxEntries: Int = SharedFilesPolicy.MAX_ARCHIVE_ENTRIES,
) {

    /** One thing that goes into an archive (zip) or comes out of one (unzip). */
    private class Planned(val entryName: String, val segments: List<String>, val isDir: Boolean, val size: Long)

    /** The archive holds more bytes than the cap allows. */
    private class TooBig : IOException("more than the byte cap")

    // ---- make a folder ------------------------------------------------------------------------

    fun mkdir(tree: String, folder: List<String>): Envelope {
        if (folder.isEmpty()) return bad("\"path\" is required: the folder to make")
        val created = makeFolders(tree, folder)
            ?: return unavailable("a file is in the way, or the document tree refused the folder")
        return Envelope.ok(buildJsonObject { put("created", created) })
    }

    // ---- copy and move ------------------------------------------------------------------------

    fun copy(tree: String, from: List<String>, to: List<String>, overwrite: Boolean): Envelope =
        transfer(tree, from, to, overwrite, removeSource = false)

    fun move(tree: String, from: List<String>, to: List<String>, overwrite: Boolean): Envelope =
        transfer(tree, from, to, overwrite, removeSource = true)

    private fun transfer(
        tree: String,
        from: List<String>,
        to: List<String>,
        overwrite: Boolean,
        removeSource: Boolean,
    ): Envelope {
        if (from.isEmpty() || to.isEmpty()) return bad("\"path\" and \"to\" must each name a file")
        val source = statOf(tree, from) ?: return notFound(from)
        if (source.isDir) return bad("\"path\" is a folder; copy and move work on one file at a time")
        if (from == to) return bad("\"to\" is the file that \"path\" already names")
        refuseTaken(tree, to, overwrite)?.let { return it }
        if (makeFolders(tree, to.dropLast(1)) == null) {
            return unavailable("could not make the folder that \"to\" sits in")
        }
        val bytes = streamFile(tree, from, to) ?: return unavailable("the document tree could not finish the copy")
        if (removeSource && !system.delete(tree, from)) {
            return unavailable("the file was copied, but the original could not be removed")
        }
        return Envelope.ok(buildJsonObject {
            if (removeSource) put("moved", true) else put("copied", bytes)
        })
    }

    /** Streams one file to another path. Null when the tree refused or the copy broke (a half-written file is removed). */
    private fun streamFile(tree: String, from: List<String>, to: List<String>): Long? {
        val input = system.openRead(tree, from) ?: return null
        val output = system.openWrite(tree, to)
        if (output == null) {
            closeQuietly(input)
            return null
        }
        return try {
            input.use { reader -> output.use { writer -> pump(reader, writer, Long.MAX_VALUE) } }
        } catch (e: IOException) {
            system.delete(tree, to)
            null
        }
    }

    // ---- zip ----------------------------------------------------------------------------------

    fun zip(tree: String, sources: List<List<String>>, to: List<String>, overwrite: Boolean): Envelope {
        if (sources.isEmpty()) return bad("\"paths\" must name at least one file or folder")
        if (to.isEmpty()) return bad("\"to\" must name the archive to make")
        val plan = ArrayList<Planned>()
        val names = HashSet<String>()
        for (source in sources) {
            if (source.isEmpty()) return bad("a path in \"paths\" is empty; name a file or a folder inside the tree")
            if (to.size >= source.size && to.subList(0, source.size) == source) {
                return bad("the archive cannot be made inside something it contains")
            }
            val top = statOf(tree, source) ?: return notFound(source)
            val base = source.last()
            if (!names.add(base)) return bad("two items are both called \"$base\"; an archive could hold only one")
            collect(tree, source, base, top, plan, 0)?.let { return it }
        }
        val declared = plan.fold(0L) { sum, item -> sum + item.size }
        if (declared > maxBytes) return bad("that is more than ${maxBytes / MEGABYTE} MB; zip less at a time")
        refuseTaken(tree, to, overwrite)?.let { return it }
        if (makeFolders(tree, to.dropLast(1)) == null) {
            return unavailable("could not make the folder that \"to\" sits in")
        }
        val output = system.openWrite(tree, to) ?: return unavailable("the document tree refused the archive")
        var files = 0
        var bytes = 0L
        try {
            ZipOutputStream(output).use { writer ->
                for (item in plan) {
                    if (item.isDir) {
                        writer.putNextEntry(ZipEntry(item.entryName))
                        writer.closeEntry()
                    } else {
                        val input = system.openRead(tree, item.segments) ?: throw IOException("a file went away")
                        input.use { reader ->
                            writer.putNextEntry(ZipEntry(item.entryName))
                            bytes += pump(reader, writer, maxBytes - bytes)
                            writer.closeEntry()
                        }
                        files += 1
                    }
                }
            }
        } catch (e: TooBig) {
            system.delete(tree, to)
            return bad("that is more than ${maxBytes / MEGABYTE} MB; zip less at a time")
        } catch (e: IOException) {
            system.delete(tree, to)
            return unavailable("the archive could not be finished, so none was kept")
        }
        return Envelope.ok(buildJsonObject {
            put("files", files)
            put("bytes", bytes)
        })
    }

    /** Adds [entry] (and, for a folder, everything under it) to [plan]. Returns the refusal, or null when it fits. */
    private fun collect(
        tree: String,
        segments: List<String>,
        entryName: String,
        entry: FilesSharedProvider.System.Entry,
        plan: MutableList<Planned>,
        depth: Int,
    ): Envelope? {
        if (plan.size >= maxEntries) return bad("more than $maxEntries entries; zip fewer at a time")
        if (!entry.isDir) {
            plan.add(Planned(entryName, segments, false, entry.size))
            return null
        }
        if (depth >= SharedFilesPolicy.MAX_ARCHIVE_DEPTH) return bad("folders are nested too deeply to zip")
        plan.add(Planned("$entryName/", segments, true, 0L))
        val children = system.listChildren(tree, segments) ?: return unavailable("could not read a folder to zip")
        for (child in children) {
            val failed = collect(tree, segments + child.name, "$entryName/${child.name}", child, plan, depth + 1)
            if (failed != null) return failed
        }
        return null
    }

    // ---- unzip --------------------------------------------------------------------------------

    fun unzip(tree: String, archive: List<String>, to: List<String>, overwrite: Boolean): Envelope {
        if (archive.isEmpty()) return bad("\"path\" must name the archive to unpack")
        val source = statOf(tree, archive) ?: return notFound(archive)
        if (source.isDir) return bad("\"path\" is a folder, not an archive")
        val plan = ArrayList<Planned>()
        inspect(tree, archive, to, plan)?.let { return it }
        refuseExisting(tree, plan, overwrite)?.let { return it }
        return unpack(tree, archive, plan)
    }

    /** First pass: reads the archive without writing anything. Fills [plan]; returns the refusal, or null when it is fine. */
    private fun inspect(tree: String, archive: List<String>, to: List<String>, plan: MutableList<Planned>): Envelope? {
        val input = system.openRead(tree, archive) ?: return notFound(archive)
        val files = HashSet<String>()
        val folders = HashSet<String>()
        var total = 0L
        try {
            ZipInputStream(input).use { reader ->
                var entry = reader.nextEntry
                while (entry != null) {
                    val inside = SharedFilesPolicy.archiveEntry(entry.name)
                        ?: return bad(
                            "the archive has an entry (\"${shown(entry.name)}\") that points outside the folder; " +
                                "nothing was unpacked",
                        )
                    val isDir = entry.isDirectory
                    total += tally(reader, maxBytes - total)
                    if (inside.isEmpty()) {
                        if (!isDir) return bad("the archive has a file with no name; nothing was unpacked")
                    } else {
                        if (plan.size >= maxEntries) {
                            return bad("the archive holds more than $maxEntries entries; nothing was unpacked")
                        }
                        val clash = clashIn(inside, isDir, files, folders)
                        if (clash != null) {
                            return bad(
                                "the archive uses \"${shown(clash)}\" twice, or as both a file and a folder; " +
                                    "nothing was unpacked",
                            )
                        }
                        plan.add(Planned(entry.name, to + inside, isDir, 0L))
                    }
                    entry = reader.nextEntry
                }
            }
        } catch (e: TooBig) {
            return bad("the archive unpacks to more than ${maxBytes / MEGABYTE} MB; nothing was unpacked")
        } catch (e: IOException) {
            return bad("that is not a readable zip archive; nothing was unpacked")
        }
        if (plan.isEmpty()) return bad("the archive has no entries, or it is not a zip file")
        return null
    }

    /** The path a name collides with inside the archive, or null. Records what the archive has used so far. */
    private fun clashIn(
        inside: List<String>,
        isDir: Boolean,
        files: MutableSet<String>,
        folders: MutableSet<String>,
    ): String? {
        for (i in 1 until inside.size) {
            val prefix = inside.subList(0, i).joinToString("/")
            if (prefix in files) return prefix
            folders.add(prefix)
        }
        val key = inside.joinToString("/")
        if (isDir) {
            if (key in files) return key
            folders.add(key)
        } else {
            if (key in files || key in folders) return key
            files.add(key)
        }
        return null
    }

    /**
     * Refuses, before anything is written, when something the archive needs is in the way: a file where a folder must
     * go, a folder where a file must go, or (unless overwrite) a file that is already there.
     */
    private fun refuseExisting(tree: String, plan: List<Planned>, overwrite: Boolean): Envelope? {
        val seen = HashMap<List<String>, List<FilesSharedProvider.System.Entry>>()
        fun find(path: List<String>): FilesSharedProvider.System.Entry? {
            val parent = path.dropLast(1)
            val children = seen.getOrPut(parent) { system.listChildren(tree, parent) ?: emptyList() }
            return children.firstOrNull { it.name == path.last() }
        }
        for (item in plan) {
            for (depth in 1 until item.segments.size) {
                val above = find(item.segments.subList(0, depth)) ?: break
                if (!above.isDir) {
                    val inTheWay = shown(item.segments.subList(0, depth).joinToString("/"))
                    return bad("\"$inTheWay\" is a file, so a folder cannot go there; nothing was unpacked")
                }
            }
            val there = find(item.segments) ?: continue
            val shownPath = shown(item.segments.joinToString("/"))
            if (item.isDir) {
                if (!there.isDir) return bad("\"$shownPath\" is a file, so a folder cannot go there; nothing was unpacked")
                continue
            }
            if (there.isDir) return bad("\"$shownPath\" is a folder, so a file cannot go there; nothing was unpacked")
            if (!overwrite) {
                return bad("\"$shownPath\" already exists; pass overwrite=true to replace it; nothing was unpacked")
            }
        }
        return null
    }

    /** Second pass: unpacks what the first pass approved. A failure here keeps what was already written. */
    private fun unpack(tree: String, archive: List<String>, plan: List<Planned>): Envelope {
        val input = system.openRead(tree, archive) ?: return notFound(archive)
        var files = 0
        var bytes = 0L
        var index = 0
        var current: List<String>? = null
        try {
            ZipInputStream(input).use { reader ->
                var entry = reader.nextEntry
                while (entry != null) {
                    val inside = SharedFilesPolicy.archiveEntry(entry.name)
                    if (inside != null && inside.isEmpty()) {
                        entry = reader.nextEntry
                        continue
                    }
                    val item = plan.getOrNull(index)
                    if (item == null || item.entryName != entry.name) throw IOException("the archive changed while it was read")
                    index += 1
                    if (item.isDir) {
                        if (makeFolders(tree, item.segments) == null) throw IOException("could not make a folder")
                    } else {
                        if (makeFolders(tree, item.segments.dropLast(1)) == null) throw IOException("could not make a folder")
                        current = item.segments
                        val output = system.openWrite(tree, item.segments) ?: throw IOException("the tree refused a file")
                        output.use { writer -> bytes += pump(reader, writer, maxBytes - bytes) }
                        current = null
                        files += 1
                    }
                    entry = reader.nextEntry
                }
            }
            if (index != plan.size) throw IOException("the archive changed while it was read")
        } catch (e: IOException) {
            current?.let { system.delete(tree, it) }
            return unavailable("unpacking stopped part way after $files file(s); what was already written is still there")
        }
        return Envelope.ok(buildJsonObject {
            put("files", files)
            put("bytes", bytes)
        })
    }

    // ---- helpers ------------------------------------------------------------------------------

    /** What is at [segments]: null when nothing, otherwise the entry. The tree root is a folder. */
    private fun statOf(tree: String, segments: List<String>): FilesSharedProvider.System.Entry? {
        if (segments.isEmpty()) return FilesSharedProvider.System.Entry("", true, 0L)
        val name = segments.last()
        return system.listChildren(tree, segments.dropLast(1))?.firstOrNull { it.name == name }
    }

    /** Makes the folder and any missing parents. True = something was made, false = already there, null = refused. */
    private fun makeFolders(tree: String, segments: List<String>): Boolean? {
        var made = false
        for (i in segments.indices) {
            val here = statOf(tree, segments.subList(0, i + 1))
            if (here != null) {
                if (!here.isDir) return null
                continue
            }
            if (!system.createDirectory(tree, segments.subList(0, i), segments[i])) return null
            made = true
        }
        return made
    }

    /** Null when [target] is free (or may be replaced); otherwise the refusal. */
    private fun refuseTaken(tree: String, target: List<String>, overwrite: Boolean): Envelope? {
        val there = statOf(tree, target) ?: return null
        val shownPath = target.joinToString("/")
        return when {
            there.isDir -> bad("\"$shownPath\" is a folder, so a file cannot go there")
            !overwrite -> bad("\"$shownPath\" already exists; pass overwrite=true to replace it")
            else -> null
        }
    }

    /** Copies [input] to [output] and returns the byte count. Throws [TooBig] past [limit] bytes. */
    private fun pump(input: InputStream, output: OutputStream, limit: Long): Long {
        val buffer = ByteArray(BUFFER)
        var total = 0L
        var n = input.read(buffer)
        while (n >= 0) {
            total += n
            if (total > limit) throw TooBig()
            output.write(buffer, 0, n)
            n = input.read(buffer)
        }
        return total
    }

    /** Reads and discards the rest of the current entry; returns how many bytes it held. Throws [TooBig] past [limit]. */
    private fun tally(input: InputStream, limit: Long): Long {
        val buffer = ByteArray(BUFFER)
        var total = 0L
        var n = input.read(buffer)
        while (n >= 0) {
            total += n
            if (total > limit) throw TooBig()
            n = input.read(buffer)
        }
        return total
    }

    private fun closeQuietly(stream: InputStream) {
        try {
            stream.close()
        } catch (e: IOException) {
            // nothing to do: the stream is not used again
        }
    }

    /** An archive's own text goes into a message only after it is cut short and stripped of control characters. */
    private fun shown(text: String): String = text.filter { it >= ' ' }.take(60)

    private fun bad(message: String) = Envelope.err(ErrorCode.INVALID_ARGS, message)

    private fun unavailable(message: String) = Envelope.err(ErrorCode.CAPABILITY_UNAVAILABLE, message)

    private fun notFound(segments: List<String>) =
        Envelope.err(ErrorCode.NOT_FOUND, "nothing at \"${segments.joinToString("/")}\" in the tree")

    private companion object {
        const val BUFFER = 64 * 1024
        const val MEGABYTE = 1024L * 1024L
    }
}
