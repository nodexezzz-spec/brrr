package com.androidlab.app

import android.app.Activity
import android.app.WallpaperManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Paint
import android.graphics.LinearGradient
import android.graphics.Shader
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.StatFs
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import java.net.URL
import java.net.URLEncoder
import org.json.JSONObject
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.DecimalFormat

private val Bg = Color(0xFF08070D)
private val Surface = Color(0xFF15121E)
private val Surface2 = Color(0xFF201A2D)
private val Purple = Color(0xFFB58CFF)
private val Muted = Color(0xFFAAA2B8)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = android.graphics.Color.rgb(8, 7, 13)
        window.navigationBarColor = android.graphics.Color.rgb(8, 7, 13)
        setContent { AndroidLabApp() }
    }
}

@Composable
fun AndroidLabApp() {
    var page by remember { mutableStateOf("Inicio") }
    var accent by remember { mutableStateOf(Purple) }
    MaterialTheme(colorScheme = darkColorScheme(primary = accent, background = Bg, surface = Surface)) {
        Scaffold(containerColor = Bg, bottomBar = {
            NavigationBar(containerColor = Color(0xFF100D17), contentColor = Muted) {
                val items = listOf("Inicio" to Icons.Default.Home, "Fondos" to Icons.Default.Wallpaper, "Temas" to Icons.Default.Palette, "Dispositivo" to Icons.Default.PhoneAndroid, "Más" to Icons.Default.GridView)
                items.forEach { (name, icon) ->
                    NavigationBarItem(selected = page == name, onClick = { page = name }, icon = { Icon(icon, null) }, label = { Text(name, fontSize = 10.sp) }, colors = NavigationBarItemDefaults.colors(selectedIconColor = accent, selectedTextColor = accent, indicatorColor = Surface2, unselectedIconColor = Muted, unselectedTextColor = Muted))
                }
            }
        }) { padding ->
            Column(Modifier.fillMaxSize().padding(padding)) {
                when (page) {
                    "Inicio" -> HomeScreen(onNavigate = { page = it })
                    "Fondos" -> WallpapersScreen(accent)
                    "Temas" -> ThemesScreen(accent) { accent = it }
                    "Dispositivo" -> DeviceScreen()
                    else -> ToolsScreen()
                }
            }
        }
    }
}

@Composable
private fun Header(title: String, subtitle: String) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 18.dp)) {
        Text(title, color = Color.White, fontSize = 27.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(4.dp))
        Text(subtitle, color = Muted, fontSize = 13.sp)
    }
}

@Composable
private fun HomeScreen(onNavigate: (String) -> Unit) {
    Column(Modifier.fillMaxSize().background(Bg).padding(bottom = 10.dp)) {
        Header("AndroidLab", "Tu móvil. Tu estilo. Tus reglas.")
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(Brush.linearGradient(listOf(Color(0xFF39205C), Color(0xFF171020), Color(0xFF111019)))).padding(20.dp)) {
                Column {
                    Text("PERSONALIZA TU ANDROID", color = Color(0xFFD8C3FF), fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
                    Spacer(Modifier.height(9.dp))
                    Text("Hazlo tuyo.", color = Color.White, fontSize = 29.sp, fontWeight = FontWeight.ExtraBold)
                    Text("Explora fondos, estilos y herramientas.", color = Color(0xFFD0C5DE), fontSize = 13.sp)
                    Spacer(Modifier.height(18.dp))
                    Button(onClick = { onNavigate("Fondos") }, colors = ButtonDefaults.buttonColors(containerColor = Purple, contentColor = Color(0xFF160D22)), shape = RoundedCornerShape(14.dp)) { Text("Explorar fondos", fontWeight = FontWeight.Bold) }
                }
            }
            Spacer(Modifier.height(22.dp))
            Text("EXPLORAR", color = Muted, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.4.sp)
            Spacer(Modifier.height(12.dp))
            val cards = listOf(Triple("Wallpapers", "Fondos para tu pantalla", Icons.Default.Wallpaper) to "Fondos", Triple("Temas", "Colores y estilos", Icons.Default.Palette) to "Temas", Triple("Device Info", "Conoce tu dispositivo", Icons.Default.Memory) to "Dispositivo", Triple("Herramientas", "Accesos y ajustes", Icons.Default.Tune) to "Más")
            cards.chunked(2).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                    row.forEach { (data, dest) -> FeatureCard(data.first, data.second, data.third, Modifier.weight(1f)) { onNavigate(dest) } }
                }
                Spacer(Modifier.height(12.dp))
            }
            Spacer(Modifier.height(10.dp))
            Text("Diseñado para Android", color = Muted, fontSize = 12.sp, modifier = Modifier.padding(bottom = 12.dp))
        }
    }
}

@Composable
private fun FeatureCard(title: String, desc: String, icon: ImageVector, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Column(modifier.clip(RoundedCornerShape(20.dp)).background(Surface).clickable { onClick() }.padding(16.dp).height(112.dp), verticalArrangement = Arrangement.SpaceBetween) {
        Icon(icon, null, tint = Purple, modifier = Modifier.size(25.dp))
        Column {
            Text(title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            Text(desc, color = Muted, fontSize = 11.sp)
        }
    }
}

private data class Wallpaper(val name: String, val colors: List<Int>)
private val wallpapers = listOf(
    Wallpaper("Nebula", listOf(0xFF6D28D9.toInt(), 0xFF111827.toInt())),
    Wallpaper("Violet Wave", listOf(0xFFC084FC.toInt(), 0xFF312E81.toInt())),
    Wallpaper("Abyss", listOf(0xFF312E81.toInt(), 0xFF020617.toInt())),
    Wallpaper("Cyber Night", listOf(0xFF7E22CE.toInt(), 0xFF0F172A.toInt())),
    Wallpaper("Aurora", listOf(0xFF0F766E.toInt(), 0xFF1E1B4B.toInt())),
    Wallpaper("Ember", listOf(0xFF9A3412.toInt(), 0xFF1C1917.toInt()))
)

private data class RemoteWallpaper(
    val title: String,
    val imageUrl: String,
    val pageUrl: String,
    val license: String,
    val author: String
)

private val wallpaperCategories = listOf(
    "Destacados" to "wallpaper nature landscape",
    "Anime" to "anime manga character",
    "Videojuegos" to "video game character",
    "Películas" to "movie film character",
    "Series" to "television series character",
    "Fantasía" to "fantasy dragon castle",
    "Ciencia ficción" to "science fiction space",
    "Naturaleza" to "nature mountains ocean",
    "Coches" to "sports car automobile",
    "Espacio" to "nebula galaxy planet",
    "AMOLED" to "dark abstract black background",
    "Pixel art" to "pixel art landscape"
)

private suspend fun searchCommonsWallpapers(term: String): List<RemoteWallpaper> = withContext(Dispatchers.IO) {
    try {
        val encoded = URLEncoder.encode("filetype:bitmap $term", "UTF-8")
        val endpoint = "https://commons.wikimedia.org/w/api.php?action=query&generator=search&gsrsearch=$encoded&gsrnamespace=6&gsrlimit=30&prop=imageinfo&iiprop=url%7Cextmetadata&iiurlwidth=800&format=json"
        val connection = URL(endpoint).openConnection()
        connection.setRequestProperty("User-Agent", "AndroidLab/1.1 (wallpaper gallery)")
        connection.connectTimeout = 12000
        connection.readTimeout = 15000
        val body = connection.getInputStream().bufferedReader().use { it.readText() }
        val root = JSONObject(body).optJSONObject("query")?.optJSONObject("pages") ?: return@withContext emptyList()
        val results = mutableListOf<RemoteWallpaper>()
        val keys = root.keys()
        while (keys.hasNext()) {
            val page = root.getJSONObject(keys.next())
            val info = page.optJSONArray("imageinfo")?.optJSONObject(0) ?: continue
            val image = info.optString("thumburl", info.optString("url"))
            if (!image.startsWith("https://")) continue
            val meta = info.optJSONObject("extmetadata")
            fun metaValue(key: String): String = meta?.optJSONObject(key)?.optString("value", "")?.replace(Regex("<[^>]*>"), "")?.take(180) ?: ""
            results.add(RemoteWallpaper(
                page.optString("title").removePrefix("File:"),
                image,
                "https://commons.wikimedia.org/wiki/" + URLEncoder.encode(page.optString("title").replace(' ', '_'), "UTF-8"),
                metaValue("LicenseShortName").ifBlank { "Licencia no indicada en los metadatos" },
                metaValue("Artist").ifBlank { "Autor no indicado" }
            ))
        }
        results
    } catch (_: Exception) {
        emptyList()
    }
}

@Composable
private fun WallpapersScreen(accent: Color) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var selectedCategory by remember { mutableStateOf("Destacados") }
    var searchText by remember { mutableStateOf("") }
    var activeSearch by remember { mutableStateOf("wallpaper nature landscape") }
    var results by remember { mutableStateOf<List<RemoteWallpaper>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf<RemoteWallpaper?>(null) }
    val favourites = remember { mutableStateListOf<RemoteWallpaper>() }

    LaunchedEffect(activeSearch) {
        loading = true
        error = ""
        results = searchCommonsWallpapers(activeSearch)
        loading = false
        if (results.isEmpty()) error = "No se encontraron imágenes. Prueba otra búsqueda."
    }

    Column(Modifier.fillMaxSize()) {
        Header("Wallpapers", "Fondos de muchas categorías para tu Android")
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = searchText,
                onValueChange = { searchText = it },
                modifier = Modifier.weight(1f),
                singleLine = true,
                placeholder = { Text("Buscar personajes, juegos, paisajes…", fontSize = 12.sp) },
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = accent,
                    unfocusedBorderColor = Surface2,
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White
                )
            )
            Spacer(Modifier.width(8.dp))
            Button(onClick = {
                selectedCategory = "Buscar"
                activeSearch = searchText.trim().ifBlank { "wallpaper" }
            }, contentPadding = PaddingValues(horizontal = 14.dp, vertical = 14.dp)) {
                Icon(Icons.Default.Search, contentDescription = "Buscar")
            }
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            wallpaperCategories.forEach { (name, term) ->
                FilterChip(
                    selected = selectedCategory == name,
                    onClick = { selectedCategory = name; activeSearch = term },
                    label = { Text(name) }
                )
            }
            FilterChip(selected = selectedCategory == "Favoritos", onClick = { selectedCategory = "Favoritos" }, label = { Text("♥ Favoritos") })
        }
        if (loading && selectedCategory != "Favoritos") {
            Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = accent)
            }
        } else {
            val shown = if (selectedCategory == "Favoritos") favourites.toList() else results
            if (shown.isEmpty()) {
                Box(Modifier.fillMaxWidth().weight(1f).padding(24.dp), contentAlignment = Alignment.Center) {
                    Text(if (selectedCategory == "Favoritos") "Aún no tienes favoritos. Abre un fondo y pulsa el corazón." else error, color = Muted)
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(2),
                    modifier = Modifier.weight(1f).padding(horizontal = 12.dp),
                    contentPadding = PaddingValues(bottom = 18.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(shown, key = { it.pageUrl }) { wallpaper ->
                        Column(Modifier.clip(RoundedCornerShape(18.dp)).background(Surface).clickable { selected = wallpaper }.padding(7.dp)) {
                            AsyncImage(model = wallpaper.imageUrl, contentDescription = wallpaper.title, modifier = Modifier.fillMaxWidth().height(220.dp).clip(RoundedCornerShape(13.dp)))
                            Text(wallpaper.title, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 12.sp, maxLines = 2, modifier = Modifier.padding(horizontal = 5.dp, vertical = 8.dp))
                            Text(wallpaper.license, color = Muted, fontSize = 9.sp, maxLines = 1, modifier = Modifier.padding(horizontal = 5.dp))
                        }
                    }
                }
            }
        }
        if (selectedCategory != "Favoritos") {
            Text("Imágenes de Wikimedia Commons. Revisa la licencia y atribución de cada imagen antes de reutilizarla.", color = Muted, fontSize = 10.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
        }
    }

    selected?.let { wallpaper ->
        AlertDialog(
            onDismissRequest = { selected = null },
            containerColor = Surface,
            title = { Text(wallpaper.title, color = Color.White, fontSize = 16.sp) },
            text = {
                Column {
                    AsyncImage(model = wallpaper.imageUrl, contentDescription = wallpaper.title, modifier = Modifier.fillMaxWidth().height(360.dp).clip(RoundedCornerShape(14.dp)))
                    Spacer(Modifier.height(8.dp))
                    Text("Licencia: \${wallpaper.license}", color = Muted, fontSize = 11.sp)
                    Text("Autor: \${wallpaper.author}", color = Muted, fontSize = 11.sp)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        try {
                            val bitmap = withContext(Dispatchers.IO) {
                                URL(wallpaper.imageUrl).openStream().use { BitmapFactory.decodeStream(it) }
                            }
                            if (bitmap != null) WallpaperManager.getInstance(context).setBitmap(bitmap)
                        } catch (_: Exception) { }
                        selected = null
                    }
                }) { Text("Aplicar fondo", color = accent) }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = {
                        if (favourites.any { it.pageUrl == wallpaper.pageUrl }) favourites.removeAll { it.pageUrl == wallpaper.pageUrl }
                        else favourites.add(wallpaper)
                    }) { Text(if (favourites.any { it.pageUrl == wallpaper.pageUrl }) "♥ Guardado" else "♡ Favorito", color = accent) }
                    TextButton(onClick = { selected = null }) { Text("Cerrar", color = Muted) }
                }
            }
        )
    }
}

private fun gradientBitmap(start: Int, end: Int): Bitmap {
    val bitmap = Bitmap.createBitmap(1080, 1920, Bitmap.Config.ARGB_8888)
    val canvas = AndroidCanvas(bitmap)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    paint.shader = LinearGradient(0f, 0f, 1080f, 1920f, start, end, Shader.TileMode.CLAMP)
    canvas.drawRect(0f, 0f, 1080f, 1920f, paint)
    return bitmap
}

@Composable
private fun ThemesScreen(current: Color, onSelect: (Color) -> Unit) {
    val options = listOf("Violet" to Color(0xFFB58CFF), "Electric blue" to Color(0xFF60A5FA), "Pink" to Color(0xFFF472B6), "Mint" to Color(0xFF5EEAD4), "Amber" to Color(0xFFFBBF24))
    Column(Modifier.fillMaxSize()) {
        Header("Temas", "Elige el color de AndroidLab")
        Column(Modifier.padding(horizontal = 16.dp)) {
            options.forEach { (name, color) ->
                Row(Modifier.fillMaxWidth().padding(vertical = 6.dp).clip(RoundedCornerShape(16.dp)).background(Surface).clickable { onSelect(color) }.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(34.dp).clip(CircleShape).background(color))
                    Text(name, color = Color.White, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f).padding(start = 14.dp))
                    if (current == color) Icon(Icons.Default.CheckCircle, null, tint = color)
                }
            }
            Spacer(Modifier.height(16.dp))
            Text("El color seleccionado cambia los elementos de AndroidLab. No modifica automáticamente el tema de todo el sistema.", color = Muted, fontSize = 12.sp)
        }
    }
}

private fun formatBytes(bytes: Long): String {
    val gb = bytes / (1024.0 * 1024.0 * 1024.0)
    return "${DecimalFormat("0.0").format(gb)} GB"
}

@Composable
private fun DeviceScreen() {
    val context = LocalContext.current
    val batteryManager = context.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
    val battery = batteryManager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
    val stat = StatFs(android.os.Environment.getDataDirectory().path)
    val total = stat.totalBytes
    val free = stat.availableBytes
    val runtime = Runtime.getRuntime()
    val ramTotal = runtime.maxMemory()
    val ramUsed = ramTotal - runtime.freeMemory()
    Column(Modifier.fillMaxSize()) {
        Header("Device Info", "Información básica de tu dispositivo")
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            InfoCard("Dispositivo", "${Build.MANUFACTURER} ${Build.MODEL}", Icons.Default.PhoneAndroid)
            InfoCard("Android", "${Build.VERSION.RELEASE} · API ${Build.VERSION.SDK_INT}", Icons.Default.Android)
            InfoCard("Batería", if (battery in 0..100) "$battery% (estimación del sistema)" else "No disponible", Icons.Default.BatteryFull)
            InfoCard("Almacenamiento total", formatBytes(total), Icons.Default.Storage)
            InfoCard("Almacenamiento disponible", formatBytes(free), Icons.Default.SdStorage)
            InfoCard("Memoria de la app", "${formatBytes(ramUsed)} usados de ${formatBytes(ramTotal)}", Icons.Default.Memory)
            Text("La memoria mostrada corresponde al proceso de AndroidLab, no a toda la RAM del teléfono.", color = Muted, fontSize = 11.sp, modifier = Modifier.padding(vertical = 12.dp))
        }
    }
}

@Composable
private fun InfoCard(title: String, value: String, icon: ImageVector) {
    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp).clip(RoundedCornerShape(16.dp)).background(Surface).padding(15.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = Purple, modifier = Modifier.size(24.dp))
        Column(Modifier.padding(start = 13.dp)) {
            Text(title, color = Muted, fontSize = 11.sp)
            Text(value, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun ToolsScreen() {
    val context = LocalContext.current
    Column(Modifier.fillMaxSize()) {
        Header("Herramientas", "Accesos directos a funciones de Android")
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            val tools = listOf(
                Triple("Ajustes de pantalla", "Brillo, tamaño y pantalla", Icons.Default.Brightness6) to Settings.ACTION_DISPLAY_SETTINGS,
                Triple("Sonido", "Volumen y vibración", Icons.Default.VolumeUp) to Settings.ACTION_SOUND_SETTINGS,
                Triple("Batería", "Uso y ahorro de energía", Icons.Default.BatterySaver) to Settings.ACTION_BATTERY_SAVER_SETTINGS,
                Triple("Almacenamiento", "Espacio y archivos", Icons.Default.Storage) to Settings.ACTION_INTERNAL_STORAGE_SETTINGS,
                Triple("Wi-Fi", "Redes inalámbricas", Icons.Default.Wifi) to Settings.ACTION_WIFI_SETTINGS,
                Triple("Bluetooth", "Dispositivos cercanos", Icons.Default.Bluetooth) to Settings.ACTION_BLUETOOTH_SETTINGS,
                Triple("Accesibilidad", "Opciones de accesibilidad", Icons.Default.Accessibility) to Settings.ACTION_ACCESSIBILITY_SETTINGS
            )
            tools.forEach { (data, action) ->
                Row(Modifier.fillMaxWidth().padding(vertical = 5.dp).clip(RoundedCornerShape(16.dp)).background(Surface).clickable {
                    try { context.startActivity(Intent(action)) } catch (_: Exception) { context.startActivity(Intent(Settings.ACTION_SETTINGS)) }
                }.padding(15.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(data.third, null, tint = Purple)
                    Column(Modifier.weight(1f).padding(start = 13.dp)) {
                        Text(data.first, color = Color.White, fontWeight = FontWeight.SemiBold)
                        Text(data.second, color = Muted, fontSize = 11.sp)
                    }
                    Icon(Icons.Default.ChevronRight, null, tint = Muted)
                }
            }
            Spacer(Modifier.height(12.dp))
            Text("AndroidLab abre los ajustes oficiales del sistema. Algunas opciones pueden variar según el fabricante.", color = Muted, fontSize = 11.sp, modifier = Modifier.padding(bottom = 18.dp))
        }
    }
}
