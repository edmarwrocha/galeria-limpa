@file:OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)

package com.galerialimpa.app

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

private fun fmtSize(b: Long): String = when {
    b >= 1L shl 30 -> "%.1f GB".format(b / 1073741824.0)
    b >= 1L shl 20 -> "%.1f MB".format(b / 1048576.0)
    b >= 1L shl 10 -> "%.0f KB".format(b / 1024.0)
    else -> "$b B"
}
private fun fmtDate(t: Long) = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()).format(Date(t))

@Composable
fun AppRoot(vm: VM) {
    val snack = remember { SnackbarHostState() }
    BackHandler(vm.screen != Screen.ALBUMS) { vm.screen = Screen.ALBUMS }
    LaunchedEffect(vm.message) { vm.message?.let { snack.showSnackbar(it); vm.message = null } }
    LaunchedEffect(vm.screen) { if (vm.screen == Screen.ALBUMS) vm.refresh() }
    Scaffold(snackbarHost = { SnackbarHost(snack) }) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            when (vm.screen) {
                Screen.ALBUMS -> AlbumsScreen(vm)
                Screen.SWIPE -> SwipeScreen(vm)
                Screen.TRASH -> TrashScreen(vm)
                Screen.DUPES -> DupesScreen(vm)
                Screen.MANUAL -> ManualScreen(vm)
            }
        }
    }
}

@Composable
fun PermissionScreen(onGrant: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(24.dp), Arrangement.Center, Alignment.CenterHorizontally) {
        Text("Galeria Limpa", fontSize = 26.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(12.dp))
        Text("Para mover fotos entre pastas e criar a pasta \"Trash\" na raiz do celular, o app precisa de acesso a todos os arquivos. Nada é enviado para fora do aparelho.")
        Spacer(Modifier.height(20.dp))
        Button(onClick = onGrant) { Text("Conceder acesso") }
    }
}

// ============================ ÁLBUNS ============================
@Composable
fun AlbumsScreen(vm: VM) {
    var newDialog by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Galeria Limpa", fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            IconButton({ vm.screen = Screen.DUPES }) { Icon(Icons.Default.ContentCopy, "Duplicadas") }
            IconButton({ vm.openTrash() }) { Icon(Icons.Default.Delete, "Lixeira") }
            IconButton({ vm.screen = Screen.MANUAL }) { Icon(Icons.Default.Settings, "Configuração e manual") }
        }
        Text(
            "Toque no álbum para limpá-lo. Marque a caixa para usá-lo como pasta de destino.",
            fontSize = 12.sp, modifier = Modifier.padding(horizontal = 12.dp)
        )
        if (vm.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        LazyColumn(Modifier.weight(1f)) {
            items(vm.albums, key = { it.path }) { a ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(a.path in vm.targets, { vm.toggleTarget(a.path) })
                    Column(Modifier.weight(1f).clickable { vm.openAlbum(a.path) }.padding(vertical = 8.dp)) {
                        Text(a.name, fontWeight = FontWeight.Medium)
                        Text(a.path, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Text("${a.count}", modifier = Modifier.padding(end = 12.dp))
                }
                HorizontalDivider()
            }
        }
        Button({ newDialog = true }, Modifier.fillMaxWidth().padding(8.dp)) {
            Icon(Icons.Default.Add, null); Spacer(Modifier.width(6.dp)); Text("Novo álbum")
        }
    }
    if (newDialog) {
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { newDialog = false },
            title = { Text("Novo álbum") },
            text = { OutlinedTextField(name, { name = it }, singleLine = true, label = { Text("Nome") }) },
            confirmButton = { TextButton({ vm.createAlbum(name); newDialog = false }) { Text("Criar") } },
            dismissButton = { TextButton({ newDialog = false }) { Text("Cancelar") } }
        )
    }
}

// ============================ LIMPEZA ============================
@Composable
fun SwipeScreen(vm: VM) {
    Column(Modifier.fillMaxSize()) {
        TopBar(vm)
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when (vm.viewMode) {
                ViewMode.CARD -> CardView(vm)
                ViewMode.THUMBS -> LazyVerticalGrid(GridCells.Adaptive(92.dp), Modifier.fillMaxSize()) {
                    gridItemsIndexed(vm.items) { i, m ->
                        AsyncImage(
                            File(m.path), null, Modifier.padding(1.dp).aspectRatio(1f)
                                .clickable { vm.index = i; vm.viewMode = ViewMode.CARD },
                            contentScale = ContentScale.Crop
                        )
                    }
                }
                ViewMode.LIST, ViewMode.DETAILS -> LazyColumn(Modifier.fillMaxSize()) {
                    itemsIndexed(vm.items) { i, m ->
                        val det = vm.viewMode == ViewMode.DETAILS
                        Row(Modifier.fillMaxWidth().clickable { vm.index = i; vm.viewMode = ViewMode.CARD }.padding(6.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            AsyncImage(File(m.path), null, Modifier.size(if (det) 64.dp else 44.dp).clip(RoundedCornerShape(6.dp)),
                                contentScale = ContentScale.Crop)
                            Spacer(Modifier.width(10.dp))
                            Column {
                                Text(m.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                if (det) Text("${fmtSize(m.size)} • ${fmtDate(m.modified)} • .${m.ext}", fontSize = 11.sp)
                            }
                        }
                    }
                }
            }
        }
        Counters(vm)
        TargetGrid(vm)
    }
}

@Composable
private fun TopBar(vm: VM) {
    var sortMenu by remember { mutableStateOf(false) }
    var viewMenu by remember { mutableStateOf(false) }
    Column {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton({ vm.screen = Screen.ALBUMS }) { Icon(Icons.Default.ArrowBack, "Voltar") }
            Text(
                "${File(vm.source ?: "").name}  ${if (vm.items.isEmpty()) 0 else vm.index + 1}/${vm.items.size}",
                Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium
            )
            IconButton({ vm.undo() }) { Icon(Icons.Default.Undo, "Desfazer") }
            Box {
                IconButton({ sortMenu = true }) { Icon(Icons.Default.Sort, "Ordenar") }
                DropdownMenu(sortMenu, { sortMenu = false }) {
                    SortKey.values().forEach { k ->
                        DropdownMenuItem(
                            text = { Text(k.label + if (k == vm.sortKey) (if (vm.sortAsc) "  ▲" else "  ▼") else "") },
                            onClick = { vm.setSort(k); sortMenu = false })
                    }
                }
            }
            Box {
                IconButton({ viewMenu = true }) { Icon(Icons.Default.ViewModule, "Modo de exibição") }
                DropdownMenu(viewMenu, { viewMenu = false }) {
                    ViewMode.values().forEach { v ->
                        DropdownMenuItem({ Text(v.label + if (v == vm.viewMode) "  ✓" else "") }, { vm.viewMode = v; viewMenu = false })
                    }
                }
            }
            IconButton({ vm.openTrash() }) { Icon(Icons.Default.Delete, "Revisar lixeira") }
            IconButton({ vm.screen = Screen.MANUAL }) { Icon(Icons.Default.Settings, "Manual") }
        }
    }
}

@Composable
private fun CardView(vm: VM) {
    val m = vm.current
    if (m == null) {
        Box(Modifier.fillMaxSize(), Alignment.Center) { Text("Álbum concluído 🎉", fontSize = 20.sp) }
        return
    }
    var dy by remember(m.path) { mutableFloatStateOf(0f) }
    val thr = with(LocalDensity.current) { 110.dp.toPx() }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val w = constraints.maxWidth.toFloat()
        Box(
            Modifier.fillMaxSize()
                .pointerInput(m.path) {
                    detectTapGestures { o -> if (o.x < w * 0.2f) vm.prev() else if (o.x > w * 0.8f) vm.next() }
                }
                .pointerInput(m.path) {
                    detectVerticalDragGestures(
                        onDragEnd = { val d = dy; dy = 0f; if (d < -thr) vm.trash() else if (d > thr) vm.favorite() },
                        onDragCancel = { dy = 0f }
                    ) { _, d -> dy += d }
                }
                .graphicsLayer { translationY = dy; alpha = 1f - (abs(dy) / (thr * 4)).coerceAtMost(0.5f) }
        ) {
            AsyncImage(File(m.path), m.name, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
        }
        if (dy < -thr) OverlayLabel("🗑 LIXEIRA", Color(0xCCD32F2F), Alignment.TopCenter)
        if (dy > thr) OverlayLabel("★ FAVORITAR", Color(0xCCF9A825), Alignment.BottomCenter)
        if (m.path in vm.favorites) Text("★", Modifier.align(Alignment.TopEnd).padding(12.dp), fontSize = 28.sp, color = Color(0xFFFFC107))
        if (m.isVideo) Text("▶ vídeo", Modifier.align(Alignment.TopStart).padding(12.dp).background(Color(0x99000000)).padding(4.dp), color = Color.White)
        Text(
            "${m.name} • ${fmtSize(m.size)} • ${fmtDate(m.modified)}",
            Modifier.align(Alignment.BottomStart).fillMaxWidth().background(Color(0x66000000)).padding(6.dp),
            color = Color.White, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun BoxScope.OverlayLabel(text: String, bg: Color, al: Alignment) {
    Text(text, Modifier.align(al).padding(24.dp).background(bg, RoundedCornerShape(10.dp)).padding(horizontal = 16.dp, vertical = 8.dp),
        color = Color.White, fontWeight = FontWeight.Bold)
}

@Composable
private fun Counters(vm: VM) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 2.dp), Arrangement.SpaceBetween) {
        Text("Na pasta: ${vm.items.size} de ${vm.total}", fontSize = 12.sp)
        Text("Saíram: ${vm.movedOut}  (lixeira: ${vm.trashed})", fontSize = 12.sp)
    }
}

@Composable
private fun TargetGrid(vm: VM) {
    val list = vm.targets.filter { it != vm.source }
    LazyVerticalGrid(
        GridCells.Adaptive(100.dp), Modifier.fillMaxWidth().heightIn(max = 150.dp),
        contentPadding = PaddingValues(4.dp)
    ) {
        item {
            Surface(
                color = Color(0xFFD32F2F), shape = RoundedCornerShape(8.dp),
                modifier = Modifier.padding(2.dp).fillMaxWidth().height(36.dp).clip(RoundedCornerShape(8.dp)).clickable { vm.trash() }
            ) {
                Row(Modifier.padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Delete, null, tint = Color.White, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Trash ${vm.trashed}", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
        items(list, key = { it }) { p -> TargetChip(vm, p) }
    }
}

@Composable
private fun TargetChip(vm: VM, path: String) {
    var menu by remember { mutableStateOf(false) }
    val n = vm.sent[path] ?: 0
    Box(Modifier.padding(2.dp)) {
        Surface(
            shape = RoundedCornerShape(8.dp),
            color = if (n > 0) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
            modifier = Modifier.fillMaxWidth().height(36.dp).clip(RoundedCornerShape(8.dp))
                .combinedClickable(onClick = { vm.sendTo(path) }, onLongClick = { menu = true })
        ) {
            Row(Modifier.padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(File(path).name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 12.sp)
                if (n > 0) Text("$n", fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
        }
        DropdownMenu(menu, { menu = false }) {
            DropdownMenuItem({ Text("Mover para o início") }, { vm.reorderTarget(path, "start"); menu = false })
            DropdownMenuItem({ Text("Mover para trás (antes)") }, { vm.reorderTarget(path, "before"); menu = false })
            DropdownMenuItem({ Text("Mover para frente (depois)") }, { vm.reorderTarget(path, "after"); menu = false })
            DropdownMenuItem({ Text("Mover para o fim") }, { vm.reorderTarget(path, "end"); menu = false })
            DropdownMenuItem({ Text("Retirar da tela (não apaga)") }, { vm.removeTarget(path); menu = false })
        }
    }
}

// ============================ LIXEIRA ============================
@Composable
fun TrashScreen(vm: VM) {
    var confirm by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton({ vm.screen = Screen.ALBUMS }) { Icon(Icons.Default.ArrowBack, "Voltar") }
            Text("Lixeira (${vm.trashFiles.size})", Modifier.weight(1f), fontWeight = FontWeight.Bold)
            TextButton({ confirm = true }, enabled = vm.trashFiles.isNotEmpty()) { Text("Esvaziar") }
        }
        LazyColumn(Modifier.weight(1f)) {
            items(vm.trashFiles, key = { it.path }) { m ->
                Row(Modifier.fillMaxWidth().padding(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    AsyncImage(File(m.path), null, Modifier.size(56.dp).clip(RoundedCornerShape(6.dp)), contentScale = ContentScale.Crop)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) { Text(m.name, maxLines = 1, overflow = TextOverflow.Ellipsis); Text(fmtSize(m.size), fontSize = 11.sp) }
                    IconButton({ vm.restore(m) }) { Icon(Icons.Default.Restore, "Restaurar") }
                }
            }
        }
    }
    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text("Excluir definitivamente?") },
        text = { Text("${vm.trashFiles.size} arquivo(s) serão apagados para sempre. Esta ação não pode ser desfeita.") },
        confirmButton = { TextButton({ vm.emptyTrash(); confirm = false }) { Text("Excluir tudo") } },
        dismissButton = { TextButton({ confirm = false }) { Text("Cancelar") } }
    )
}

// ============================ DUPLICADAS ============================
@Composable
fun DupesScreen(vm: VM) {
    Column(Modifier.fillMaxSize()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton({ vm.screen = Screen.ALBUMS }) { Icon(Icons.Default.ArrowBack, "Voltar") }
            Text("Detector de duplicadas", Modifier.weight(1f), fontWeight = FontWeight.Bold)
        }
        if (vm.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        Row(Modifier.padding(8.dp)) {
            Button({ vm.findDupes() }, enabled = !vm.busy) { Text("Procurar") }
            Spacer(Modifier.width(8.dp))
            Button({ vm.trashExtras() }, enabled = vm.dupes.isNotEmpty() && !vm.busy) { Text("Mandar extras para Trash") }
        }
        Text("Em cada grupo a primeira cópia é preservada.", fontSize = 12.sp, modifier = Modifier.padding(horizontal = 12.dp))
        LazyColumn(Modifier.weight(1f)) {
            items(vm.dupes) { g ->
                Column(Modifier.padding(8.dp)) {
                    Text("${g.size} cópias • ${fmtSize(g[0].size)}", fontSize = 12.sp)
                    Row { g.take(4).forEachIndexed { i, m ->
                        Box { AsyncImage(File(m.path), null, Modifier.padding(2.dp).size(80.dp), contentScale = ContentScale.Crop)
                            if (i == 0) Text("✓", Modifier.background(Color(0xCC2E7D32)).padding(2.dp), color = Color.White) }
                    } }
                }
                HorizontalDivider()
            }
        }
    }
}

// ============================ MANUAL ============================
@Composable
fun ManualScreen(vm: VM) {
    Column(Modifier.fillMaxSize()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton({ vm.screen = Screen.ALBUMS }) { Icon(Icons.Default.ArrowBack, "Voltar") }
            Text("Manual do usuário", fontWeight = FontWeight.Bold)
        }
        Text(MANUAL, Modifier.verticalScroll(rememberScrollState()).padding(16.dp))
    }
}

private val MANUAL = """
GESTOS
• Arrastar para CIMA → envia a foto para a pasta "Trash" (raiz do celular).
• Arrastar para BAIXO → favorita / desfavorita e avança.
• Tocar na borda DIREITA da imagem → próxima. Borda ESQUERDA → anterior.

PASTAS DE DESTINO
• Na tela inicial, marque a caixa dos álbuns que quer usar como destino (quantos quiser).
• Em "Novo álbum" você cria uma pasta nova (em Pictures).
• Durante a limpeza, toque em um botão de pasta para mover a foto atual para ela.
• Botões em azul mostram as pastas que já receberam fotos, com o contador.
• Pressione e segure uma pasta para: mover para o início/antes/depois/fim, ou retirá-la da tela
  (isso NÃO apaga a pasta, só a tira da lista de destinos).

CONTADORES
• "Na pasta": fotos restantes no álbum aberto / total inicial.
• "Saíram": fotos que já saíram do álbum (e quantas foram para a lixeira).

ORDENAR E EXIBIR
• Botão de ordenar: data, nome, extensão ou tamanho (toque de novo para inverter).
• Botão de exibição: cartão (gestos), miniaturas, lista ou detalhes.

DESFAZER E REVISAR
• Botão ↶ desfaz as últimas ações, uma por vez (também depois de fechar o app).
• Botão da lixeira abre a revisão: restaure itens ou esvazie definitivamente (pede confirmação).

DUPLICADAS
• Na tela inicial, ícone de cópias: encontra arquivos idênticos e mantém uma cópia de cada.

SEGURANÇA DOS DADOS
• Cada movimentação é gravada em disco na hora. Se o app fechar, nada é perdido.
• Arquivos só são apagados de verdade ao esvaziar a lixeira, depois da sua confirmação.
""".trimIndent()
