package com.nodex.gameportstudio

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.io.InputStream

class MainActivity : Activity() {
    private lateinit var result: TextView
    private lateinit var selected: TextView
    private var selectedUri: Uri? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.rgb(10, 8, 18)
        window.navigationBarColor = Color.rgb(10, 8, 18)
        val page = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(24, 28, 24, 24); setBackgroundColor(Color.rgb(10, 8, 18)) }
        val scroll = ScrollView(this).apply { addView(page) }
        page.addView(label("GAMEPORT STUDIO", 27f, Color.WHITE, true))
        page.addView(label("Native port builder • GBA / GB / GBC analysis", 14f, Color.rgb(184, 160, 220), false))
        page.addView(space(22))
        page.addView(label("Importa una ROM para identificar su consola y leer sus datos básicos. GB y GBC ya tienen un backend de recompilación estática que genera proyectos Android nativos mediante la herramienta de compilación del repositorio. GBA utiliza su backend ARM/Thumb y necesita integración específica por juego. Esta app todavía analiza ROMs; la generación del APK se ejecuta con los scripts del proyecto.", 15f, Color.LTGRAY, false))
        page.addView(space(18))
        page.addView(Button(this).apply { text = "SELECCIONAR ROM"; setOnClickListener { openRomPicker() } }, matchWrap())
        selected = label("Ningún archivo seleccionado", 14f, Color.LTGRAY, false)
        page.addView(selected)
        page.addView(Button(this).apply { text = "ANALIZAR ARCHIVO"; setOnClickListener { analyzeSelected() } }, matchWrap())
        page.addView(space(16))
        result = label("El informe aparecerá aquí.", 14f, Color.WHITE, false).apply { setPadding(16, 16, 16, 16); setBackgroundColor(Color.rgb(27, 21, 39)) }
        page.addView(result, matchWrap())
        page.addView(space(16))
        page.addView(Button(this).apply {
            text = "VER FLUJO DE COMPILACIÓN NATIVA"
            setOnClickListener {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/nodexezzz-spec/brrr/blob/main/docs/PORTING_PIPELINE.md")))
            }
        }, matchWrap())
        page.addView(space(10))
        page.addView(Button(this).apply {
            text = "GENERAR APK NATIVO GB / GBC"
            setOnClickListener {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/nodexezzz-spec/brrr/blob/main/docs/GB_GBC_ANDROID.md")))
            }
        }, matchWrap())
        page.addView(space(20))
        page.addView(label("ESTADO DEL PROYECTO", 17f, Color.WHITE, true))
        page.addView(label("• GB / GBC: backend LR35902 de recompilación estática integrado; genera proyectos Android con un script local.\n• GBA: recompilador ARM/Thumb y primer port nativo específico en desarrollo.\n• La app Android aún no convierte ROMs por sí sola.\n• Compatibilidad experimental: cada juego debe compilarse y probarse por separado.", 14f, Color.LTGRAY, false))
        setContentView(scroll)
    }

    private fun openRomPicker() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply { addCategory(Intent.CATEGORY_OPENABLE); type = "*/*" }
        startActivityForResult(intent, REQUEST_ROM)
    }

    @Deprecated("Legacy result API")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST_ROM && resultCode == Activity.RESULT_OK) {
            selectedUri = data?.data
            selected.text = selectedUri?.lastPathSegment ?: "Archivo seleccionado"
            result.text = "Archivo seleccionado. Pulsa ANALIZAR ARCHIVO."
        }
    }

    private fun analyzeSelected() {
        val uri = selectedUri ?: run { result.text = "Primero selecciona un archivo .gb, .gbc o .gba."; return }
        try {
            val header = contentResolver.openInputStream(uri)?.use { readHeader(it) } ?: error("No se pudo leer el archivo")
            result.text = RomInspector.inspect(header)
        } catch (e: Exception) { result.text = "No se pudo analizar: ${e.message ?: "error desconocido"}" }
    }

    private fun readHeader(input: InputStream): ByteArray {
        val bytes = ByteArray(0x200); var offset = 0
        while (offset < bytes.size) { val n = input.read(bytes, offset, bytes.size - offset); if (n <= 0) break; offset += n }
        return bytes.copyOf(offset)
    }
    private fun label(value: String, size: Float, color: Int, bold: Boolean) = TextView(this).apply { text = value; textSize = size; setTextColor(color); if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD); setPadding(0, 7, 0, 7) }
    private fun space(height: Int) = View(this).apply { layoutParams = LinearLayout.LayoutParams(1, height) }
    private fun matchWrap() = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
    companion object { private const val REQUEST_ROM = 41 }
}

private object RomInspector {
    fun inspect(header: ByteArray): String {
        if (header.size < 0x150) return "Archivo demasiado pequeño para una cabecera GB/GBC/GBA válida."
        val gbaTitle = ascii(header, 0xA0, 12)
        val gbaCode = ascii(header, 0xAC, 4)
        val gbTitle = ascii(header, 0x134, 16)
        val looksGba = gbaCode.length == 4 && gbaCode.all { it.isLetterOrDigit() } && gbaCode.any { it.isLetter() }
        val looksGb = (header[0x104].toInt() and 0xFF) == 0xCE && (header[0x105].toInt() and 0xFF) == 0xED && (header[0x106].toInt() and 0xFF) == 0x66
        return when {
            looksGba -> "Formato detectado: Game Boy Advance\nTítulo: ${gbaTitle.ifBlank { "Desconocido" }}\nCódigo: $gbaCode\n\nCabecera reconocida. Para crear un port nativo hace falta un proyecto de recompilación específico para esta versión del juego."
            looksGb -> { val flag = header[0x143].toInt() and 0xFF; val platform = if (flag == 0x80 || flag == 0xC0) "Game Boy Color" else "Game Boy"; "Formato detectado: $platform\nTítulo: ${gbTitle.ifBlank { "Desconocido" }}\n\nBackend GB/GBC disponible: usa tools/build-gb-android-port.sh con esta ROM local para generar el proyecto Android. La app solo analiza el archivo; no lo sube a ningún servidor." }
            else -> "No se reconoce una cabecera GB/GBC/GBA estándar. Comprueba que el archivo no esté comprimido ni dañado."
        }
    }
    private fun ascii(data: ByteArray, start: Int, length: Int): String = data.copyOfRange(start, minOf(start + length, data.size)).map { it.toInt().toChar() }.joinToString("").replace(Regex("[^\\x20-\\x7E]"), "").trim()
}
