package com.nodex.gameportstudio

import android.app.Activity
import android.content.Intent
import android.content.res.AssetManager
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.view.View
import android.widget.*
import android.text.InputType
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.io.ByteArrayOutputStream
import java.time.Instant
import java.util.zip.GZIPOutputStream
import android.util.Base64
import java.io.File
import java.io.FileOutputStream

class MainActivity : Activity() {
    private lateinit var result: TextView
    private lateinit var selected: TextView
    private lateinit var tokenInput: EditText
    private var selectedName = "game.gb"
    private var romBytes: ByteArray? = null
    private var pendingApkFile: File? = null
    // Kept only for the unused legacy cloud-build method; the local flow never uses it.
    private var pendingApk: ByteArray? = null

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
    }

    private external fun runTccSmokeTest(assetManager: AssetManager, filesPath: String): String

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

    private fun runLocalPortPipeline() {
        val bytes = romBytes ?: run { result.text = "Selecciona primero una ROM GB/GBC."; return }
        result.text = "Copiando runtime y preparando recompilador GB + TinyCC…"
        Thread {
            val message = try {
                copyAssetTree("gameport_gbrt/include", File(filesDir, "gameport-gbrt/include"))
                runGbRecompilerAndCompile(bytes, selectedName, filesDir.absolutePath, assets, applicationInfo.nativeLibraryDir)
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

    private fun runNativeCompilerSmokeTest() {
        result.text = "Preparando TinyCC ARM64 y ejecutando la prueba local…"
        Thread {
            val message = try {
                runTccSmokeTest(assets, filesDir.absolutePath)
            } catch (e: Throwable) {
                "ERROR: ${e.message ?: e.javaClass.simpleName}"
            }
            runOnUiThread { result.text = message }
        }.start()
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

    private fun api(url:String,token:String,accept:String="application/vnd.github+json"):HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod="GET"; connectTimeout=20000; readTimeout=30000; instanceFollowRedirects=false
            setRequestProperty("Accept",accept); setRequestProperty("Authorization","Bearer $token")
            setRequestProperty("X-GitHub-Api-Version","2022-11-28"); setRequestProperty("User-Agent","GamePort-Studio-Android")
        }

    private fun json(url:String,token:String):JSONObject {
        val c=api(url,token); val status=c.responseCode
        val body=(if(status in 200..299)c.inputStream else c.errorStream)?.bufferedReader()?.use{it.readText()} ?: ""
        c.disconnect()
        if(status !in 200..299) throw IllegalStateException("GitHub API HTTP $status: ${runCatching{JSONObject(body).optString("message")}.getOrDefault(body.take(160))}")
        return JSONObject(body)
    }

    private fun fetchApk(assetUrl:String,token:String):ByteArray {
        val c=api(assetUrl,token,"application/octet-stream"); val status=c.responseCode
        if(status==200) return c.inputStream.use{it.readBytes()}.also{c.disconnect()}
        val location=c.getHeaderField("Location"); c.disconnect()
        require(status in listOf(301,302,303,307,308) && !location.isNullOrBlank()) { "GitHub no pudo descargar el APK (HTTP $status)." }
        val signed=URL(location).openConnection() as HttpURLConnection
        signed.connectTimeout=20000; signed.readTimeout=120000
        val finalStatus=signed.responseCode
        require(finalStatus in 200..299) { signed.disconnect(); "La descarga falló (HTTP $finalStatus)." }
        return signed.inputStream.use{it.readBytes()}.also{signed.disconnect()}
    }

    private fun submitPortBuild() {
        val rom=romBytes ?: run { result.text="Primero selecciona una ROM GB/GBC válida."; return }
        val token=tokenInput.text.toString().trim()
        if(token.isBlank()) { result.text="Introduce un token temporal. Esta versión todavía depende de GitHub."; return }
        tokenInput.isEnabled=false; result.text="Enviando ROM a la compilación…"
        Thread {
            try {
                val zipped=ByteArrayOutputStream().use{out->GZIPOutputStream(out).use{it.write(rom)};out.toByteArray()}
                val payload=Base64.encodeToString(zipped,Base64.NO_WRAP)
                require(payload.length<=58000) { "ROM demasiado grande para el canal actual." }
                val title="PORT-BUILD: "+selectedName.take(70)
                val body="<!-- GAMEPORT_ROM_START -->\n"+payload+"\n<!-- GAMEPORT_ROM_END -->"
                val request=JSONObject().put("title",title).put("body",body).toString()
                val post=(URL("https://api.github.com/repos/nodexezzz-spec/brrr/issues").openConnection() as HttpURLConnection).apply {
                    requestMethod="POST"; connectTimeout=20000; readTimeout=30000; doOutput=true
                    setRequestProperty("Accept","application/vnd.github+json"); setRequestProperty("Authorization","Bearer $token")
                    setRequestProperty("X-GitHub-Api-Version","2022-11-28"); setRequestProperty("User-Agent","GamePort-Studio-Android")
                    setRequestProperty("Content-Type","application/json; charset=utf-8")
                }
                post.outputStream.use{it.write(request.toByteArray(Charsets.UTF_8))}
                val status=post.responseCode
                val response=(if(status in 200..299)post.inputStream else post.errorStream)?.bufferedReader()?.use{it.readText()} ?: ""
                post.disconnect()
                if(status !in 200..299) throw IllegalStateException("No se pudo crear la solicitud (HTTP $status): ${JSONObject(response).optString("message","revisa permisos")}")
                val issue=JSONObject(response); val number=issue.getInt("number")
                val created=runCatching{Instant.parse(issue.optString("created_at")).toEpochMilli()}.getOrDefault(System.currentTimeMillis())
                runOnUiThread{result.text="Solicitud #$number creada. Esperando la compilación…"}
                val runsUrl="https://api.github.com/repos/nodexezzz-spec/brrr/actions/workflows/build-gb-port.yml/runs?event=issues&per_page=30"
                val deadline=System.currentTimeMillis()+12*60*1000
                var done=false
                while(System.currentTimeMillis()<deadline && !done) {
                    val runs=json(runsUrl,token).optJSONArray("workflow_runs")
                    if(runs!=null) for(i in 0 until runs.length()) {
                        val run=runs.getJSONObject(i)
                        val started=runCatching{Instant.parse(run.optString("created_at")).toEpochMilli()}.getOrDefault(0L)
                        val display=run.optString("display_title")
                        if(started>=created-120000 && (display==title || display.contains(selectedName.take(30),true))) {
                            if(run.optString("status")=="completed") {
                                val conclusion=run.optString("conclusion")
                                if(conclusion!="success") throw IllegalStateException("La compilación terminó: $conclusion. Revisa VER COMPILACIONES.")
                                done=true
                            }
                            break
                        }
                    }
                    if(!done) { runOnUiThread{result.text="Compilando el port… solicitud #$number. Comprobando automáticamente."}; Thread.sleep(5000) }
                }
                if(!done) throw IllegalStateException("La compilación no terminó en 12 minutos. Revisa VER COMPILACIONES.")
                val release=json("https://api.github.com/repos/nodexezzz-spec/brrr/releases/tags/game-port-$number",token)
                val assets=release.optJSONArray("assets") ?: error("La Release no contiene archivos.")
                var asset:String?=null
                for(i in 0 until assets.length()) { val a=assets.getJSONObject(i); if(a.optString("name")=="Game-Port-GB-debug.apk") asset=a.optString("url") }
                val apk=fetchApk(asset ?: error("No se encontró el APK en la Release."),token)
                require(apk.size>100000 && apk[0]==0x50.toByte() && apk[1]==0x4B.toByte()) { "El archivo recibido no parece un APK válido." }
                pendingApk=apk
                runOnUiThread {
                    tokenInput.setText(""); tokenInput.isEnabled=true
                    result.text="¡Compilación terminada! Elige dónde guardar el APK."
                    startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                        addCategory(Intent.CATEGORY_OPENABLE); type="application/vnd.android.package-archive"
                        putExtra(Intent.EXTRA_TITLE,selectedName.substringBeforeLast('.',selectedName)+"-port.apk")
                    },REQUEST_SAVE_APK)
                }
            } catch(e:Exception) {
                runOnUiThread{result.text="No se pudo completar el port: ${e.message}"; tokenInput.setText(""); tokenInput.isEnabled=true}
            }
        }.start()
    }

    private fun label(s:String,size:Float,color:Int,bold:Boolean)=TextView(this).apply{ text=s;textSize=size;setTextColor(color);if(bold)setTypeface(typeface,android.graphics.Typeface.BOLD);setPadding(0,7,0,7) }
    private fun space(h:Int)=View(this).apply{layoutParams=LinearLayout.LayoutParams(1,h)}
    private fun matchWrap()=LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,LinearLayout.LayoutParams.WRAP_CONTENT)
    companion object {
        init { System.loadLibrary("gameport-native") }
        private const val REQUEST_ROM=41
        private const val REQUEST_SAVE_APK=42
    }
}
