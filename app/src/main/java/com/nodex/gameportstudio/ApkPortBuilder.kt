package com.nodex.gameportstudio

import android.content.Context
import com.android.apksig.ApkSigner
import com.android.apksig.ApkVerifier
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.PrivateKey
import java.security.KeyPairGenerator
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import javax.security.auth.x500.X500Principal
import java.math.BigInteger
import java.util.Date
import java.security.cert.X509Certificate
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/**
 * Turns the SDL2 player template into a separate installable package.
 * The ROM-specific native library is produced by TinyCC; this class only
 * replaces that library, patches the fixed-length package id and signs it.
 */
internal object ApkPortBuilder {
    private const val TEMPLATE_ASSET = "gameport-player-template.apk"
    private const val KEY_ALIAS = "gameport_local_apk_signing_v1"
    private const val TEMPLATE_PACKAGE = "com.nodex.gp00000000"

    fun build(context: Context, linkedLibrary: File, romFile: File, output: File): String {
        require(linkedLibrary.isFile) {
            "No se generó libmain.so. Ruta esperada: ${linkedLibrary.absolutePath}"
        }
        require(linkedLibrary.length() >= 64) {
            "libmain.so está truncada: ${linkedLibrary.length()} bytes en ${linkedLibrary.absolutePath}"
        }
        requireArm64Elf(linkedLibrary,"La biblioteca ARM64 generada")
        require(romFile.isFile && romFile.length() in 0x150L..(32L*1024L*1024L)){"La ROM no existe o supera 32 MiB."}
        val packageId=packageId(romFile)
        val work=File(context.filesDir,"apk-build").apply{deleteRecursively();mkdirs()}
        val template = File(work, "player-template.apk")
        context.assets.open(TEMPLATE_ASSET).use { input ->
            FileOutputStream(template).use { input.copyTo(it) }
        }
        val unsigned = File(work, "port-unsigned.apk")
        rewriteTemplate(template, unsigned, linkedLibrary, packageId)
        signAndVerify(unsigned, output)
        unsigned.delete()
        return packageId
    }

    /**
     * Exercises the APK packaging/signing path independently of ROM recompilation.
     * It uses the template's placeholder libmain.so as a harmless stand-in, then
     * verifies the produced APK and removes all temporary test files.
     */
    fun selfTest(context: Context): String {
        val work = File(context.cacheDir, "apk-builder-self-test").apply {
            deleteRecursively()
            mkdirs()
        }
        try {
            val template = File(work, "template.apk")
            context.assets.open(TEMPLATE_ASSET).use { input ->
                FileOutputStream(template).use { input.copyTo(it) }
            }
            val placeholder = File(work, "placeholder-libmain.so")
            ZipFile(template).use { zip ->
                val entry = zip.getEntry("lib/arm64-v8a/libmain.so")
                    ?: error("La plantilla no contiene lib/arm64-v8a/libmain.so.")
                zip.getInputStream(entry).use { input ->
                    FileOutputStream(placeholder).use { input.copyTo(it) }
                }
            }
            requireArm64Elf(placeholder, "La biblioteca placeholder de la plantilla")

            // The builder only hashes ROM bytes for a package ID; this fixture
            // deliberately does not pretend to be a valid or playable ROM.
            val fixture=File(work,"fixture.gb").apply{writeBytes(ByteArray(0x150){index->(index*31).toByte()})}
            val output=File(work,"builder-self-test.apk")
            val packageId=build(context,placeholder,fixture,output)

            require(output.isFile && output.length() > 4096) {
                "El generador no produjo un APK de tamaño válido."
            }
            val verification = ApkVerifier.Builder(output).build().verify()
            require(verification.isVerified) {
                "La verificación criptográfica falló: " +
                    verification.errors.joinToString("; ")
            }
            ZipFile(output).use { apk ->
                require(apk.getEntry("AndroidManifest.xml") != null) {
                    "El APK generado no contiene AndroidManifest.xml."
                }
                val nativeEntry = apk.getEntry("lib/arm64-v8a/libmain.so")
                    ?: error("El APK generado no contiene libmain.so.")
                val packedLibrary = File(work, "packed-libmain.so")
                apk.getInputStream(nativeEntry).use { input -> FileOutputStream(packedLibrary).use { input.copyTo(it) } }
                requireArm64Elf(packedLibrary, "La biblioteca nativa empaquetada")
            }
            return "GENERADOR APK: OK\n" +
                "Plantilla SDL2: leída\n" +
                "Biblioteca nativa placeholder: extraída y empaquetada\n" +
                "Identificador de paquete: $packageId\n" +
                "Firma local: válida\n" +
                "Verificación ApkVerifier: correcta\n" +
                "APK de prueba: ${output.length() / 1024} KB\n\n" +
                "No se ha compilado ni ejecutado ningún juego. Esta prueba solo valida el constructor y la firma del APK."
        } finally {
            work.deleteRecursively()
        }
    }

    private fun requireArm64Elf(file:File,description:String){
        require(file.isFile&&file.length() in 64L..(512L*1024L*1024L)){"$description vacía, truncada o demasiado grande."}
        RandomAccessFile(file,"r").use{r->
            val header=ByteArray(64);r.readFully(header);val h=ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
            require(header[0]==0x7f.toByte()&&header[1]=='E'.code.toByte()&&header[2]=='L'.code.toByte()&&header[3]=='F'.code.toByte()&&header[4]==2.toByte()&&header[5]==1.toByte()){"$description no es ELF64 little-endian."}
            val type=h.getShort(16).toInt() and 0xffff;val machine=h.getShort(18).toInt() and 0xffff
            require(type==3&&machine==183){"$description no es ELF compartida AArch64."}
            val off=h.getLong(32);val entsize=h.getShort(54).toInt() and 0xffff;val count=h.getShort(56).toInt() and 0xffff
            require(off>=64&&entsize==56&&count in 1..4096&&off+entsize.toLong()*count<=r.length()){"Tabla de segmentos ELF inválida."}
            var load=false;var dynamic=false
            repeat(count){i->
                r.seek(off+i.toLong()*entsize);val ph=ByteArray(56);r.readFully(ph);val p=ByteBuffer.wrap(ph).order(ByteOrder.LITTLE_ENDIAN)
                val pt=p.getInt(0);val pos=p.getLong(8);val fs=p.getLong(32);val ms=p.getLong(40)
                require(pos>=0&&fs>=0&&ms>=fs&&pos+fs<=r.length()){"Segmento ELF fuera de límites."}
                if(pt==1)load=true;if(pt==2)dynamic=true
            }
            require(load&&dynamic){"Faltan segmentos LOAD/DYNAMIC."}
        }
    }

    private fun packageId(rom:File):String{val digest=MessageDigest.getInstance("SHA-256");rom.inputStream().use{input->val buf=ByteArray(65536);while(true){val n=input.read(buf);if(n<0)break;digest.update(buf,0,n)}};return "com.nodex.gp"+digest.digest().take(4).joinToString(""){"%02x".format(it)}}

    private fun rewriteTemplate(template: File, output: File, library: File, packageId: String) {
        require(packageId.length == TEMPLATE_PACKAGE.length) { "El identificador del paquete no tiene la longitud esperada." }
        var manifestFound = false
        var libraryFound = false
        ZipFile(template).use { zip ->
            ZipOutputStream(BufferedOutputStream(FileOutputStream(output))).use { out ->
                val entries = zip.entries()
                while (entries.hasMoreElements()) {
                    val entry = entries.nextElement()
                    val name = entry.name
                    if (name.startsWith("META-INF/") || name == "META-INF") continue
                    val replacement = when (name) {
                        "AndroidManifest.xml" -> {
                            manifestFound = true
                            patchPackageId(zip.getInputStream(entry).use { it.readBytes() }, packageId)
                        }
                        "lib/arm64-v8a/libmain.so" -> {
                            libraryFound = true
                            library.readBytes()
                        }
                        else -> {
                            val bytes = zip.getInputStream(entry).use { it.readBytes() }
                            patchPackageId(bytes, packageId, required = false)
                        }
                    }
                    val newEntry = ZipEntry(name)
                    newEntry.time = 0L
                    out.putNextEntry(newEntry)
                    out.write(replacement)

                    out.closeEntry()
                }
            }
        }
        require(manifestFound) { "La plantilla no contiene AndroidManifest.xml." }
        require(libraryFound) { "La plantilla no contiene libmain.so para sustituir." }
    }

    private fun patchPackageId(source: ByteArray, packageId: String, required: Boolean = true): ByteArray {
        val result = source.copyOf()
        var replacements = 0
        val encodings = listOf(Charsets.UTF_8, Charsets.UTF_16LE)
        for (charset in encodings) {
            val oldBytes = TEMPLATE_PACKAGE.toByteArray(charset)
            val newBytes = packageId.toByteArray(charset)
            require(oldBytes.size == newBytes.size)
            var index = 0
            while (index <= result.size - oldBytes.size) {
                var match = true
                for (i in oldBytes.indices) {
                    if (result[index + i] != oldBytes[i]) { match = false; break }
                }
                if (match) {
                    System.arraycopy(newBytes, 0, result, index, newBytes.size)
                    replacements++
                    index += oldBytes.size
                } else index++
            }
        }
        if (required) require(replacements > 0) {
            "No se pudo actualizar el identificador de paquete de la plantilla."
        }
        return result
    }

    private fun signAndVerify(unsigned: File, output: File) {
        // Android Keystore keeps the same signing identity across app updates;
        // the private key is never written into the APK or uploaded anywhere.
        val keyStore = java.security.KeyStore.getInstance("AndroidKeyStore")
        keyStore.load(null)
        if (!keyStore.containsAlias(KEY_ALIAS)) {
            val now = System.currentTimeMillis()
            val generator = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_RSA, "AndroidKeyStore")
            generator.initialize(
                KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY)
                    .setKeySize(2048)
                    .setDigests(KeyProperties.DIGEST_SHA256, KeyProperties.DIGEST_SHA512)
                    .setSignaturePaddings(KeyProperties.SIGNATURE_PADDING_RSA_PKCS1)
                    .setCertificateSubject(X500Principal("CN=GamePort Studio Local"))
                    .setCertificateSerialNumber(BigInteger.ONE)
                    .setCertificateNotBefore(Date(now - 86_400_000L))
                    .setCertificateNotAfter(Date(now + 20L * 365L * 24L * 60L * 60L * 1000L))
                    .build()
            )
            generator.generateKeyPair()
        }
        val privateKey = keyStore.getKey(KEY_ALIAS, null) as? PrivateKey
            ?: error("No se encontró la clave privada del Android Keystore.")
        val certificate = keyStore.getCertificate(KEY_ALIAS) as? X509Certificate
            ?: error("No se encontró el certificado del Android Keystore.")
        val signer = ApkSigner.SignerConfig.Builder("GamePort", privateKey, listOf(certificate)).build()
        if (output.exists()) output.delete()
        ApkSigner.Builder(listOf(signer))
            .setInputApk(unsigned)
            .setOutputApk(output)
            .setV1SigningEnabled(true)
            .setV2SigningEnabled(true)
            .setV3SigningEnabled(true)
            .setMinSdkVersion(26)
            .build()
            .sign()

        val verification = ApkVerifier.Builder(output).build().verify()
        require(verification.isVerified) {
            "Android no aceptaría el APK firmado: " + verification.errors.joinToString("; ")
        }
    }
}
