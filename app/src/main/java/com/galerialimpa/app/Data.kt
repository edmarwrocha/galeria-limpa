package com.galerialimpa.app

import android.content.Context
import android.media.MediaScannerConnection
import android.os.Environment
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

data class Media(val path: String, val name: String, val size: Long, val modified: Long, val mime: String) {
    val isVideo get() = mime.startsWith("video")
    val ext get() = name.substringAfterLast('.', "").lowercase()
    val dir get() = path.substringBeforeLast('/')
}

data class Album(val path: String, val name: String, val count: Int)
data class MoveRecord(val from: String, val to: String, val kind: String) // kind: "trash" | "move"

enum class SortKey(val label: String) { DATE("Data"), NAME("Nome"), EXT("Extensão"), SIZE("Tamanho") }
enum class ViewMode(val label: String) { CARD("Cartão (gestos)"), THUMBS("Miniaturas"), LIST("Lista"), DETAILS("Detalhes") }

class Repo(private val ctx: Context) {
    val root: File = Environment.getExternalStorageDirectory()
    val trashDir = File(root, "Trash")

    /** Lê imagens e vídeos indexados pelo MediaStore (galeria do aparelho). */
    fun scanAll(): List<Media> {
        val out = mutableListOf<Media>()
        val uri = MediaStore.Files.getContentUri("external")
        val F = MediaStore.Files.FileColumns
        val proj = arrayOf(F.DATA, F.SIZE, F.DATE_MODIFIED, F.MIME_TYPE)
        val sel = "${F.MEDIA_TYPE} IN (?,?)"
        val args = arrayOf(F.MEDIA_TYPE_IMAGE.toString(), F.MEDIA_TYPE_VIDEO.toString())
        try {
            ctx.contentResolver.query(uri, proj, sel, args, null)?.use { c ->
                while (c.moveToNext()) {
                    val p = c.getString(0) ?: continue
                    val f = File(p)
                    if (!f.exists()) continue
                    out += Media(p, f.name, c.getLong(1), c.getLong(2) * 1000, c.getString(3) ?: "")
                }
            }
        } catch (_: Exception) {
        }
        return out
    }

    fun mediaOf(path: String): Media {
        val f = File(path)
        val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(f.extension.lowercase()) ?: "image/*"
        return Media(path, f.name, f.length(), f.lastModified(), mime)
    }

    /** Move (rename; se falhar, copia e apaga). Nunca perde o arquivo: só apaga a origem se a cópia estiver íntegra. */
    fun move(src: String, destDir: File): String? {
        return try {
            destDir.mkdirs()
            if (destDir == trashDir) File(destDir, ".nomedia").createNewFile()
            val s = File(src)
            var d = File(destDir, s.name)
            var n = 1
            while (d.exists()) {
                val suffix = if (s.extension.isEmpty()) "" else "." + s.extension
                d = File(destDir, "${s.nameWithoutExtension}_$n$suffix"); n++
            }
            if (!s.renameTo(d)) {
                s.copyTo(d)
                if (d.length() == s.length()) s.delete() else { d.delete(); return null }
            }
            MediaScannerConnection.scanFile(ctx, arrayOf(src, d.absolutePath), null, null)
            d.absolutePath
        } catch (e: Exception) {
            null
        }
    }

    fun listTrash(): List<Media> =
        trashDir.listFiles()?.filter { it.isFile && it.name != ".nomedia" }?.map { mediaOf(it.path) }
            ?.sortedByDescending { it.modified } ?: emptyList()

    fun emptyTrash() {
        trashDir.listFiles()?.filter { it.isFile && it.name != ".nomedia" }?.forEach { it.delete() }
    }

    /** Fotos/vídeos exatamente iguais (mesmo tamanho + mesmo MD5). */
    fun duplicates(items: List<Media>): List<List<Media>> =
        items.groupBy { it.size }.filter { it.value.size > 1 }.values.flatMap { g ->
            g.groupBy { md5(it.path) }.filterKeys { it.isNotEmpty() }.values.filter { it.size > 1 }
        }

    private fun md5(path: String): String = try {
        val md = MessageDigest.getInstance("MD5")
        File(path).inputStream().use { i ->
            val buf = ByteArray(64 * 1024)
            while (true) { val r = i.read(buf); if (r < 0) break; md.update(buf, 0, r) }
        }
        md.digest().joinToString("") { "%02x".format(it) }
    } catch (_: Exception) { "" }
}

/** Diário de operações salvo em disco a cada movimento: permite desfazer e sobrevive a fechamentos/crashes. */
class Journal(ctx: Context) {
    private val file = File(ctx.filesDir, "journal.json")
    private val stack = mutableListOf<MoveRecord>()

    init {
        try {
            if (file.exists()) {
                val a = JSONArray(file.readText())
                for (i in 0 until a.length()) {
                    val o = a.getJSONObject(i)
                    stack += MoveRecord(o.getString("f"), o.getString("t"), o.getString("k"))
                }
            }
        } catch (_: Exception) {
        }
    }

    @Synchronized fun push(r: MoveRecord) { stack += r; if (stack.size > 3000) stack.removeAt(0); save() }
    @Synchronized fun pop(): MoveRecord? { val r = stack.removeLastOrNull(); save(); return r }
    @Synchronized fun origin(to: String): String? = stack.lastOrNull { it.to == to }?.from
    @Synchronized fun removeWhere(p: (MoveRecord) -> Boolean) { stack.removeAll(p); save() }

    private fun save() {
        try {
            val a = JSONArray()
            stack.forEach { a.put(JSONObject().put("f", it.from).put("t", it.to).put("k", it.kind)) }
            val tmp = File(file.path + ".tmp")
            tmp.writeText(a.toString())
            tmp.renameTo(file)
        } catch (_: Exception) {
        }
    }
}
