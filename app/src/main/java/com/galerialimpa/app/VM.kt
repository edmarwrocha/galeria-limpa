package com.galerialimpa.app

import android.app.Application
import android.content.Context
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.io.File

enum class Screen { ALBUMS, SWIPE, TRASH, DUPES, MANUAL }

class VM(app: Application) : AndroidViewModel(app) {
    val repo = Repo(app)
    private val journal = Journal(app)
    private val prefs = app.getSharedPreferences("galeria", Context.MODE_PRIVATE)

    var screen by mutableStateOf(Screen.ALBUMS)
    var albums by mutableStateOf(listOf<Album>())
    private var all by mutableStateOf(listOf<Media>())
    var source by mutableStateOf<String?>(null)
    var items by mutableStateOf(listOf<Media>())
    var index by mutableIntStateOf(0)
    var total by mutableIntStateOf(0)
    var movedOut by mutableIntStateOf(0)
    var trashed by mutableIntStateOf(0)
    val sent = mutableStateMapOf<String, Int>()
    var targets by mutableStateOf(loadTargets())
    var favorites by mutableStateOf(prefs.getStringSet("fav", emptySet())!!.toSet())
    var sortKey by mutableStateOf(runCatching { SortKey.valueOf(prefs.getString("sk", "DATE")!!) }.getOrDefault(SortKey.DATE))
    var sortAsc by mutableStateOf(prefs.getBoolean("asc", false))
    var viewMode by mutableStateOf(ViewMode.CARD)
    var message by mutableStateOf<String?>(null)
    var trashFiles by mutableStateOf(listOf<Media>())
    var dupes by mutableStateOf(listOf<List<Media>>())
    var busy by mutableStateOf(false)

    val current: Media? get() = items.getOrNull(index)

    // ---------- Álbuns ----------
    fun refresh() {
        viewModelScope.launch {
            busy = true
            val l = withContext(Dispatchers.IO) { repo.scanAll() }
            all = l
            val list = l.groupBy { it.dir }
                .filterKeys { !it.startsWith(repo.trashDir.path) }
                .map { Album(it.key, File(it.key).name, it.value.size) }.toMutableList()
            targets.filter { t -> list.none { it.path == t } }.forEach { list += Album(it, File(it).name, 0) }
            albums = list.sortedBy { it.name.lowercase() }
            busy = false
        }
    }

    fun openAlbum(path: String) {
        source = path
        sent.clear(); movedOut = 0; trashed = 0
        items = sorted(all.filter { it.dir == path })
        total = items.size
        index = 0
        screen = Screen.SWIPE
    }

    fun createAlbum(name: String) {
        val clean = name.trim().replace(Regex("[\\\\/:*?\"<>|]"), "_")
        if (clean.isEmpty()) return
        val dir = File(repo.root, "Pictures/$clean")
        dir.mkdirs()
        if (dir.path !in targets) { targets = targets + dir.path; saveTargets() }
        refresh()
    }

    // ---------- Ordenação ----------
    private fun sorted(l: List<Media>): List<Media> {
        val s = when (sortKey) {
            SortKey.DATE -> l.sortedBy { it.modified }
            SortKey.NAME -> l.sortedBy { it.name.lowercase() }
            SortKey.EXT -> l.sortedWith(compareBy({ it.ext }, { it.name.lowercase() }))
            SortKey.SIZE -> l.sortedBy { it.size }
        }
        return if (sortAsc) s else s.reversed()
    }

    fun setSort(k: SortKey) {
        if (k == sortKey) sortAsc = !sortAsc else { sortKey = k; sortAsc = (k == SortKey.NAME || k == SortKey.EXT) }
        prefs.edit().putString("sk", sortKey.name).putBoolean("asc", sortAsc).apply()
        val cur = current?.path
        items = sorted(items)
        index = items.indexOfFirst { it.path == cur }.coerceAtLeast(0)
    }

    // ---------- Navegação ----------
    fun next() { if (index < items.size - 1) index++ }
    fun prev() { if (index > 0) index-- }

    // ---------- Ações por gesto ----------
    fun trash() = moveCurrent(repo.trashDir, "trash", null)
    fun sendTo(target: String) = moveCurrent(File(target), "move", target)

    fun favorite() {
        val m = current ?: return
        favorites = if (m.path in favorites) favorites - m.path else favorites + m.path
        prefs.edit().putStringSet("fav", favorites).apply()
        next()
    }

    private fun moveCurrent(dest: File, kind: String, key: String?) {
        val m = current ?: return
        val pos = index
        // Atualiza a tela na hora (otimista) e move o arquivo em segundo plano.
        items = items.filter { it.path != m.path }
        if (index >= items.size) index = maxOf(0, items.size - 1)
        movedOut++
        if (kind == "trash") trashed++ else if (key != null) sent[key] = (sent[key] ?: 0) + 1
        viewModelScope.launch {
            val np = withContext(Dispatchers.IO) { repo.move(m.path, dest) }
            if (np == null) {
                items = items.toMutableList().also { it.add(minOf(pos, it.size), m) }
                movedOut--
                if (kind == "trash") trashed-- else if (key != null) sent[key] = maxOf(0, (sent[key] ?: 1) - 1)
                message = "Não foi possível mover ${m.name}"
            } else withContext(Dispatchers.IO) { journal.push(MoveRecord(m.path, np, kind)) }
        }
    }

    fun undo() {
        viewModelScope.launch {
            val r = withContext(Dispatchers.IO) { journal.pop() }
            if (r == null) { message = "Nada para desfazer"; return@launch }
            val np = withContext(Dispatchers.IO) { repo.move(r.to, File(r.from).parentFile!!) }
            if (np == null) { message = "Não foi possível desfazer (o arquivo ainda existe?)"; return@launch }
            movedOut = maxOf(0, movedOut - 1)
            if (r.kind == "trash") trashed = maxOf(0, trashed - 1)
            else { val k = File(r.to).parent ?: ""; sent[k] = maxOf(0, (sent[k] ?: 1) - 1) }
            if (File(r.from).parent == source) {
                val m = repo.mediaOf(np)
                items = items.toMutableList().also { it.add(minOf(index, it.size), m) }
            }
            message = "Desfeito: ${File(np).name}"
        }
    }

    // ---------- Pastas de destino ----------
    private fun loadTargets(): List<String> = try {
        val a = JSONArray(prefs.getString("targets", "[]"))
        List(a.length()) { a.getString(it) }
    } catch (_: Exception) { emptyList() }

    private fun saveTargets() = prefs.edit().putString("targets", JSONArray(targets).toString()).apply()

    fun toggleTarget(p: String) { targets = if (p in targets) targets - p else targets + p; saveTargets() }
    fun removeTarget(p: String) { targets = targets - p; saveTargets() }

    /** mode: start | before | after | end */
    fun reorderTarget(p: String, mode: String) {
        val l = targets.toMutableList()
        val i = l.indexOf(p); if (i < 0) return
        l.removeAt(i)
        val j = when (mode) { "start" -> 0; "before" -> maxOf(0, i - 1); "after" -> minOf(l.size, i + 1); else -> l.size }
        l.add(j, p)
        targets = l; saveTargets()
    }

    // ---------- Lixeira ----------
    fun openTrash() {
        viewModelScope.launch { trashFiles = withContext(Dispatchers.IO) { repo.listTrash() }; screen = Screen.TRASH }
    }

    fun restore(m: Media) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                val dest = journal.origin(m.path)?.let { File(it).parentFile } ?: File(repo.root, "Pictures/Restaurados")
                if (repo.move(m.path, dest) != null) journal.removeWhere { it.to == m.path }
            }
            trashFiles = withContext(Dispatchers.IO) { repo.listTrash() }
        }
    }

    fun emptyTrash() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { repo.emptyTrash(); journal.removeWhere { it.kind == "trash" } }
            trashFiles = emptyList()
            message = "Lixeira esvaziada"
        }
    }

    // ---------- Duplicadas ----------
    fun findDupes() {
        viewModelScope.launch {
            busy = true
            dupes = withContext(Dispatchers.IO) { repo.duplicates(all.filter { !it.path.startsWith(repo.trashDir.path) }) }
            busy = false
            if (dupes.isEmpty()) message = "Nenhuma duplicada exata encontrada"
        }
    }

    fun trashExtras() {
        viewModelScope.launch {
            busy = true
            var n = 0
            withContext(Dispatchers.IO) {
                dupes.forEach { g -> g.drop(1).forEach { m ->
                    repo.move(m.path, repo.trashDir)?.let { journal.push(MoveRecord(m.path, it, "trash")); n++ }
                } }
            }
            dupes = emptyList(); busy = false
            message = "$n duplicadas enviadas para a Trash (a primeira de cada grupo foi mantida)"
            refresh()
        }
    }
}
