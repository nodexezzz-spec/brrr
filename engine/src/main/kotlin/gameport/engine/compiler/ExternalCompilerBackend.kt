package gameport.engine.compiler

import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Executes real compiler binaries shipped in the app-private toolchains directory.
 * Expected layout: filesDir/toolchains/{clang,zig,gcc,cproc}/bin/...
 *
 * No backend aliases another compiler. Missing executables are reported as unavailable.
 */
class ExternalCompilerBackend(
    override val id: CompilerId,
    private val executable: File,
    private val workingDirectory: File,
    private val includeDirectories: List<File>,
    private val libraryDirectories: List<File>,
    private val libraries: List<String> = listOf("gameport-native"),
    private val timeoutSeconds: Long = 180
) : CompilerBackend {

    override fun isAvailable(): Boolean =
        id != CompilerId.CPROC &&
            executable.isFile && executable.canExecute() && workingDirectory.isDirectory

    override fun compile(request: CompilerRequest, cancellation: BuildCancellation): File {
        require(isAvailable()) { "${id.name}: ejecutable no instalado: $executable" }
        require(request.sourceFiles.isNotEmpty()) { "No hay fuentes C para compilar." }
        val outputDir = File(request.outputDirectory, id.name.lowercase()).apply { mkdirs() }
        val output = File(outputDir, "libmain.so")
        output.delete()

        val command = commandLine(request, output)
        val process = ProcessBuilder(command)
            .directory(workingDirectory)
            .redirectErrorStream(true)
            .start()
        val log = StringBuilder()
        val reader = Thread {
            process.inputStream.bufferedReader().useLines { lines ->
                lines.forEach { line -> synchronized(log) { log.append(line).append('\n') } }
            }
        }.apply { isDaemon = true; start() }

        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(timeoutSeconds)
        try {
            while (process.isAlive) {
                if (cancellation.isCancelled()) {
                    process.destroyForcibly()
                    throw InterruptedException("${id.name}: cancelado porque otro compilador ganó.")
                }
                if (System.nanoTime() >= deadline) {
                    process.destroyForcibly()
                    throw IllegalStateException("${id.name}: tiempo máximo de compilación agotado.")
                }
                process.waitFor(150, TimeUnit.MILLISECONDS)
            }
            reader.join(2_000)
            check(process.exitValue() == 0) {
                "${id.name}: terminó con código ${process.exitValue()}\n$log"
            }
            check(isArm64SharedObject(output)) {
                "${id.name}: no produjo ELF64 ET_DYN para AArch64."
            }
            return output
        } finally {
            if (process.isAlive) process.destroyForcibly()
            reader.interrupt()
        }
    }

    private fun commandLine(request: CompilerRequest, output: File): List<String> {
        val sources = request.sourceFiles.map { it.absolutePath }
        val includes = includeDirectories.flatMap { listOf("-I", it.absolutePath) }
        val librariesArgs = libraryDirectories.flatMap { listOf("-L", it.absolutePath) }
        val target = request.targetTriple + request.androidApi
        val common = listOf(
            "-shared", "-fPIC", "-Dmain=SDL_main",
            "-Wl,-soname,libmain.so",
            "-o", output.absolutePath
        ) + includes + sources + librariesArgs + libraries.map { "-l$it" }

        return when (id) {
            CompilerId.CLANG -> listOf(executable.absolutePath, "--target=$target") + common
            CompilerId.ZIG -> listOf(executable.absolutePath, "cc", "-target", target) + common
            CompilerId.GCC -> listOf(executable.absolutePath) + common
            CompilerId.CPROC -> error(
                "cproc no implementa generación PIC/shared objects en su backend QBE actual; " +
                    "no puede producir un .so Android válido y no participa en esta carrera."
            )
            CompilerId.TINYCC -> error("TinyCC usa el backend JNI integrado, no un ejecutable externo.")
        }
    }

    private fun isArm64SharedObject(file: File): Boolean {
        if (!file.isFile || file.length() < 64) return false
        return file.inputStream().use { input ->
            val h = ByteArray(64)
            if (input.read(h) != h.size) return@use false
            h[0] == 0x7f.toByte() && h[1] == 'E'.code.toByte() &&
                h[2] == 'L'.code.toByte() && h[3] == 'F'.code.toByte() &&
                h[4] == 2.toByte() && h[5] == 1.toByte() &&
                (h[16].toInt() and 0xff) == 3 && (h[17].toInt() and 0xff) == 0 &&
                (h[18].toInt() and 0xff) == 183 && (h[19].toInt() and 0xff) == 0
        }
    }
}

/** Constructs only real, independently installed executables. */
object AndroidCompilerBackendFactory {
    fun create(
        toolchainsDirectory: File,
        workingDirectory: File,
        includes: List<File>,
        libraries: List<File>
    ): List<CompilerBackend> = listOf(
        ExternalCompilerBackend(CompilerId.CLANG,
            File(toolchainsDirectory, "clang/bin/clang"), workingDirectory, includes, libraries),
        ExternalCompilerBackend(CompilerId.ZIG,
            File(toolchainsDirectory, "zig/zig"), workingDirectory, includes, libraries),
        ExternalCompilerBackend(CompilerId.GCC,
            File(toolchainsDirectory, "gcc/bin/aarch64-unknown-linux-android-gcc"), workingDirectory, includes, libraries),
        ExternalCompilerBackend(CompilerId.CPROC,
            File(toolchainsDirectory, "cproc/bin/cproc"), workingDirectory, includes, libraries)
    )
}
