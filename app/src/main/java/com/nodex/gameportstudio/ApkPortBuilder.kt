package com.nodex.gameportstudio

import android.content.Context
import com.android.apksig.ApkSigner
import com.android.apksig.ApkVerifier
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.KeyStore
import java.security.PrivateKey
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
    private const val KEYSTORE_ASSET = "gameport-signing/gameport.keystore"
    private const val STORE_PASSWORD = "gameport-local-signing"
    private const val KEY_ALIAS = "gameport"
    private const val TEMPLATE_PACKAGE = "com.nodex.gp00000000"

    fun build(context: Context, linkedLibrary: File, rom: ByteArray, output: File): String {
        require(linkedLibrary.isFile && linkedLibrary.length() > 4096) {
            "No se encontró la biblioteca ARM64 enlazada."
        }
        val packageId = packageId(rom)
        val work = File(context.filesDir, "apk-build").apply { mkdirs() }
        val template = File(work, "player-template.apk")
        val keyStoreFile = File(work, "gameport.keystore")
        context.assets.open(TEMPLATE_ASSET).use { input ->
            FileOutputStream(template).use { input.copyTo(it) }
        }
        context.assets.open(KEYSTORE_ASSET).use { input ->
            FileOutputStream(keyStoreFile).use { input.copyTo(it) }
        }
        val unsigned = File(work, "port-unsigned.apk")
        rewriteTemplate(template, unsigned, linkedLibrary, packageId)
        signAndVerify(unsigned, output, keyStoreFile)
        unsigned.delete()
        return packageId
    }

    private fun packageId(rom: ByteArray): String {
        val hash = MessageDigest.getInstance("SHA-256").digest(rom)
            .take(4).joinToString("") { "%02x".format(it) }
        return "com.nodex.gp" + hash
    }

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
                        else -> null
                    }
                    val newEntry = ZipEntry(name)
                    newEntry.time = 0L
                    out.putNextEntry(newEntry)
                    if (replacement != null) {
                        out.write(replacement)
                    } else {
                        zip.getInputStream(entry).use { it.copyTo(out) }
                    }
                    out.closeEntry()
                }
            }
        }
        require(manifestFound) { "La plantilla no contiene AndroidManifest.xml." }
        require(libraryFound) { "La plantilla no contiene libmain.so para sustituir." }
    }

    private fun patchPackageId(manifest: ByteArray, packageId: String): ByteArray {
        val oldBytes = TEMPLATE_PACKAGE.toByteArray(Charsets.UTF_8)
        val newBytes = packageId.toByteArray(Charsets.UTF_8)
        require(oldBytes.size == newBytes.size)
        val result = manifest.copyOf()
        var index = 0
        var replacements = 0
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
        require(replacements > 0) { "No se pudo actualizar el identificador de paquete de la plantilla." }
        return result
    }

    private fun signAndVerify(unsigned: File, output: File, keyStoreFile: File) {
        val keyStore = KeyStore.getInstance("JKS")
        FileInputStream(keyStoreFile).use { keyStore.load(it, STORE_PASSWORD.toCharArray()) }
        val privateKey = keyStore.getKey(KEY_ALIAS, STORE_PASSWORD.toCharArray()) as? PrivateKey
            ?: error("No se encontró la clave privada de firma.")
        val certificates = keyStore.getCertificateChain(KEY_ALIAS)
            ?.map { it as X509Certificate }
            ?: error("No se encontró el certificado de firma.")
        val signer = ApkSigner.SignerConfig.Builder("GamePort", privateKey, certificates).build()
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
