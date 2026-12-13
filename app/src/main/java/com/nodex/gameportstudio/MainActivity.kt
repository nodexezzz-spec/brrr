package com.nodex.gameportstudio

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.os.IBinder
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.content.res.AssetManager
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.view.View
import android.widget.*
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipFile

class MainActivity : Activity() {
    private lateinit var result: TextView
    private lateinit var selected: TextView
    private var selectedName = "game.gb"
    private var romBytes: ByteArray? = null
    private var pendingApkFile: File? = null
    private var nativeLoadError: String? = null
    private var tccService: Messenger? = null
    private var tccServiceBound = false
    private var tccTestRunning = false
    private val tccReply = Messenger(Handler(Looper.getMainLooper()) { message ->
        result.text = message.data.getString("result") ?: "ERROR: TinyCC no devolvió resultado."
        tccTestRunning = false
        unbindTccService()
        true
    })
    private val tccConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            tccService = Messenger(service)
            val request = Message.obtain(null, TccTestService.MSG_RUN_SMOKE_TEST).apply {
                data = android.os.Bundle().apply { putString("filesPath", filesDir.absolutePath) }
                replyTo = tccReply
            }
            try { tccService?.send(request) }
            catch (e: Throwable) {
                tccTestRunning = false
                result.text = "ERROR enviando prueba al proceso TinyCC: ${e.message ?: e.javaClass.simpleName}"
                unbindTccService()
            }
        }
        override fun onServiceDisconnected(name: ComponentName?) {
            tccService = null
            tccTestRunning = false
            result.text = "EL PROCESO DE TINYCC SE HA CERRADO INESPERADAMENTE. GamePort Studio sigue funcionando."
            unbindTccService()
        }
        override fun onBindingDied(name: ComponentName?) {
            tccService = null
            tccTestRunning = false
            result.text = "ERROR: Android ha terminado el enlace con el proceso TinyCC."
            unbindTccService()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.rgb(10,8,18)
        window.navigationBarColor = Color.rgb(10,8,18)
        val page = LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setPadding(24,28,24,24); setBackgroundColor(Color.rgb(10,8,18)) }
        val scroll = ScrollView(this).apply { addView(page) }
        page.addView(label("GAMEPORT STUDIO",27f,Color.WHITE,true))
        page.addView(label("Creador de ports nativos • Game Boy / Color",14f,Color.rgb(184,160,220),false))
        page.addView(space(12))
        page.addView(Button(this).apply {
            text = "PROBAR COMPILADOR C LOCAL"
            setOnClickListener { runNativeCompilerSmokeTest() }
        }, matchWrap())
        page.addView(label("Compilación local GB → ARM64 + SDL2. Genera un APK independiente firmado en el dispositivo.",12f,Color.rgb(184,160,220),false))
        page.addView(space(8))
        page.addView(Button(this).apply {
            text = "PROBAR GENERADOR DE APK"
            setOnClickListener { runApkBuilderSmokeTest() }
        }, matchWrap())
        page.addView(label("Comprueba por separado la plantilla, el empaquetado, la firma local y la verificación del APK, sin necesitar una ROM recompilada.",12f,Color.rgb(184,160,220),false))
        page.addView(space(18))
        page.addView(label("1. Selecciona una ROM GB o GBC",17f,Color.WHITE,true))
        page.addView(Button(this).apply { text="SELECCIONAR ROM"; setOnClickListener { openRomPicker() } },matchWrap())
        selected=label("Ningún archivo seleccionado",14f,Color.LTGRAY,false); page.addView(selected)
        page.addView(space(14))
        page.addView(label("2. Recompilar en el dispositivo",17f,Color.WHITE,true))
        page.addView(Button(this).apply {
            text = "CREAR PORT Y GENERAR APK"
            setOnClickListener { runLocalPortPipeline() }
        },matchWrap())
        page.addView(label("Recompila el juego, enlaza libmain.so con el runtime SDL2/GB y empaqueta el reproductor como APK independiente.",12f,Color.rgb(184,160,220),false))
        page.addView(space(12))
        result=label("Selecciona una ROM GB/GBC compatible y pulsa CREAR PORT Y GENERAR APK.",14f,Color.WHITE,false).apply { setPadding(16,16,16,16); setBackgroundColor(Color.rgb(27,21,39)) }
        page.addView(result,matchWrap())
        page.addView(space(18))
        page.addView(label("Compatibilidad",17f,Color.WHITE,true))
        page.addView(label("El recompilador GB Recompiled es experimental. No todos los juegos ni todas las ROM funcionarán; el APK generado se firma localmente para instalación manual.",14f,Color.LTGRAY,false))
        page.addView(space(14))
        page.addView(Button(this).apply { text="VER COMPILACIONES"; setOnClickListener { startActivity(Intent(Intent.ACTION_VIEW,Uri.parse("https://github.com/nodexezzz-spec/brrr/actions"))) } },matchWrap())
        setContentView(scroll)
        val previousCrash = File(filesDir, "last-crash.txt")
        if (previousCrash.isFile) {
            val report = try { previousCrash.readText() } catch (_: Exception) { "No se pudo leer el informe." }
            AlertDialog.Builder(this)
                .setTitle("Se detectó un cierre anterior")
                .setMessage(report.take(12000))
                .setPositiveButton("Compartir informe") { _, _ ->
                    val share = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_SUBJECT, "GamePort Studio crash report")
                        putExtra(Intent.EXTRA_TEXT, report)
                    }
                    startActivity(Intent.createChooser(share, "Enviar informe de error"))
                }
                .setNegativeButton("Cerrar", null)
                .show()
        }
        // Deliberately do not load native code during startup. Some linker or
        // JNI failures can terminate the process before Android draws the UI.
        // Native code is loaded only when the user explicitly starts a compiler test.
    }

    private external fun runGbRecompilerAndCompile(rom: ByteArray, romName: String, filesPath: String, assetManager: AssetManager, nativeLibraryDir: String): String

    private fun copyAssetTree(assetPath: String, destination: File) {
        val children = assets.list(assetPath) ?: emptyArray()
        if (children.isNotEmpty()) {
            if (!destination.exists()) destination.mkdirs()
            children.forEach { child -> copyAssetTree("$assetPath/$child", File(destination, child)) }
        } else {
            destination.parentFile?.mkdirs()
            assets.open(assetPath).use { input -> FileOutputStream(destination).use { output -> input.copyTo(output) } }
        }
    }

    private fun prepareLinkLibraries(): File {
        val directory = File(filesDir, "gameport-link-libs").apply { mkdirs() }
        ZipFile(applicationInfo.sourceDir).use { apk ->
            listOf("libgameport-native.so", "libSDL2.so").forEach { library ->
                val destination = File(directory, library)
                val entry = apk.getEntry("lib/arm64-v8a/$library")
                    ?: error("Falta $library dentro de GamePort Studio.")
                apk.getInputStream(entry).use { input ->
                    FileOutputStream(destination).use { output -> input.copyTo(output) }
                }
            }
        }
        return directory
    }

    private fun ensureNativeLoaded(): Boolean {
        nativeLoadError?.let { result.text = "Motor nativo no disponible: $it"; return false }
        return try {
            System.loadLibrary("gameport-native")
            true
        } catch (e: Throwable) {
            nativeLoadError = "${e.javaClass.simpleName}: ${e.message ?: "sin detalle"}"
            result.text = "ERROR CARGANDO EL MOTOR NATIVO\\n$nativeLoadError"
            false
        }
    }

    private fun runLocalPortPipeline() {
        if (!ensureNativeLoaded()) return
        val bytes = romBytes ?: run { result.text = "Selecciona primero una ROM GB/GBC."; return }
        result.text = "Copiando runtime y preparando recompilador GB + TinyCC…"
        Thread {
            val message = try {
                copyAssetTree("gameport_gbrt/include", File(filesDir, "gameport-gbrt/include"))
                val linkLibraries = prepareLinkLibraries()
                runGbRecompilerAndCompile(bytes, selectedName, filesDir.absolutePath, assets, linkLibraries.absolutePath)
            } catch (e: Throwable) {
                "ERROR: ${e.message ?: e.javaClass.simpleName}"
            }
            if (message.startsWith("ERROR:") || message.startsWith("ERROR ")) {
                runOnUiThread { result.text = message }
            } else {
                val marker = "PORT_LINKED|"
                if (!message.contains(marker)) {
                    runOnUiThread { result.text = message }
                } else {
                    val linkedPath = message.substringAfterLast(marker).trim()
                    val linkedLibrary = File(linkedPath)
                    val outputApk = File(cacheDir, "GamePort-${selectedName.substringBeforeLast('.', selectedName)}.apk")
                    try {
                        val packageId = ApkPortBuilder.build(this, linkedLibrary, bytes, outputApk)
                        runOnUiThread {
                            pendingApkFile = outputApk
                            result.text = "¡APK DEL PORT GENERADO Y FIRMADO!\nPaquete: $packageId\nTamaño: ${outputApk.length() / 1024} KB\nElige dónde guardarlo."
                            startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                                addCategory(Intent.CATEGORY_OPENABLE)
                                type = "application/vnd.android.package-archive"
                                putExtra(Intent.EXTRA_TITLE, "${selectedName.substringBeforeLast('.', selectedName)}-port.apk")
                            }, REQUEST_SAVE_APK)
                        }
                    } catch (e: Throwable) {
                        runOnUiThread { result.text = "ERROR creando el APK: ${e.message ?: e.javaClass.simpleName}" }
                    }
                }
            }
        }.start()
    }

    private fun runApkBuilderSmokeTest() {
        result.text = "Probando plantilla, empaquetado ZIP, firma y verificación del APK…"
        Thread {
            val message = try {
                ApkPortBuilder.selfTest(this)
            } catch (e: Throwable) {
                "ERROR en la prueba del generador APK: ${e.message ?: e.javaClass.simpleName}"
            }
            runOnUiThread { result.text = message }
        }.start()
    }

    private fun runNativeCompilerSmokeTest() {
        if (tccTestRunning) return
        tccTestRunning = true
        result.text = "Iniciando proceso independiente para TinyCC ARM64…"
        try {
            val intent = Intent(this, TccTestService::class.java)
            tccServiceBound = bindService(intent, tccConnection, Context.BIND_AUTO_CREATE)
            if (!tccServiceBound) {
                tccTestRunning = false
                result.text = "ERROR: Android no pudo iniciar el servicio aislado de TinyCC."
            }
        } catch (e: Throwable) {
            tccTestRunning = false
            result.text = "ERROR iniciando TinyCC: ${e.message ?: e.javaClass.simpleName}"
        }
    }

    private fun unbindTccService() {
        if (tccServiceBound) {
            try { unbindService(tccConnection) } catch (_: Throwable) {}
            tccServiceBound = false
        }
        tccService = null
    }

    override fun onDestroy() {
        unbindTccService()
        super.onDestroy()
    }

    private fun openRomPicker() {
        startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply { addCategory(Intent.CATEGORY_OPENABLE); type="*/*" },REQUEST_ROM)
    }

    @Deprecated("Legacy result API")
    override fun onActivityResult(requestCode:Int,resultCode:Int,data:Intent?) {
        super.onActivityResult(requestCode,resultCode,data)
        if(resultCode!=RESULT_OK || data?.data==null) return
        if(requestCode==REQUEST_ROM) {
            val uri=data.data!!
            selectedName=try { contentResolver.query(uri,arrayOf(OpenableColumns.DISPLAY_NAME),null,null,null)?.use { if(it.moveToFirst()) it.getString(0) else null } ?: "game.gb" } catch(_:Exception) { "game.gb" }
            try {
                romBytes=contentResolver.openInputStream(uri)?.use { it.readBytes() }
                val bytes=romBytes ?: error("No se pudo leer el archivo")
                selected.text="$selectedName • ${bytes.size} bytes • ${validateGb(bytes)}"
                result.text="ROM válida. Pulsa CREAR PORT Y GENERAR APK."
            } catch(e:Exception) { romBytes=null; selected.text=selectedName; result.text="ROM no válida: ${e.message}" }
        } else if(requestCode==REQUEST_SAVE_APK) {
            try {
                contentResolver.openOutputStream(data.data!!,"w")!!.use { output ->
                    val apk = pendingApkFile ?: error("APK no disponible")
                    apk.inputStream().use { it.copyTo(output) }
                }
                pendingApkFile?.delete()
                pendingApkFile=null
                result.text="APK guardado. Instálalo desde Archivos; Android puede pedir autorización para instalar apps desde esta fuente."
            } catch(e:Exception) { result.text="No se pudo guardar el APK: ${e.message}" }
        }
    }

    private fun validateGb(b:ByteArray):String {
        require(b.size>=0x150) { "archivo demasiado pequeño" }
        require(b[0x104]==0xCE.toByte() && b[0x105]==0xED.toByte() && b[0x106]==0x66.toByte()) { "no parece una ROM GB/GBC sin comprimir" }
        var sum=0; for(i in 0x134 until 0x14D) sum=(sum-(b[i].toInt() and 255)-1) and 255
        require(sum==(b[0x14D].toInt() and 255)) { "checksum de cabecera incorrecto" }
        val cgb=b[0x143].toInt() and 255
        return if(cgb==0x80 || cgb==0xC0) "Game Boy Color" else "Game Boy"
    }

    private fun label(s:String,size:Float,color:Int,bold:Boolean)=TextView(this).apply{ text=s;textSize=size;setTextColor(color);if(bold)setTypeface(typeface,android.graphics.Typeface.BOLD);setPadding(0,7,0,7) }
    private fun space(h:Int)=View(this).apply{layoutParams=LinearLayout.LayoutParams(1,h)}
    private fun matchWrap()=LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,LinearLayout.LayoutParams.WRAP_CONTENT)
    companion object {
        private const val REQUEST_ROM=41
        private const val REQUEST_SAVE_APK=42
    }
}
