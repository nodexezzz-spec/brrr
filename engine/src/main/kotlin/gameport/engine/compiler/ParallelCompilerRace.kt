package gameport.engine.compiler

import java.io.File
import java.util.concurrent.Callable
import java.util.concurrent.CompletionService
import java.util.concurrent.ExecutionException
import java.util.concurrent.ExecutorCompletionService
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.atomic.AtomicBoolean

enum class CompilerId { CLANG, ZIG, GCC, CPROC, TINYCC }

data class CompilerRequest(
    val sourceFiles: List<File>,
    val outputDirectory: File,
    val targetTriple: String = "aarch64-linux-android",
    val androidApi: Int = 26
)

data class CompilerArtifact(
    val compiler: CompilerId,
    val sharedLibrary: File,
    val elapsedMillis: Long
)

data class CompilerAttempt(
    val compiler: CompilerId,
    val status: Status,
    val message: String,
    val elapsedMillis: Long = 0
) {
    enum class Status { WAITING, RUNNING, UNAVAILABLE, FAILED, INVALID_OUTPUT, LOST_RACE, WINNER }
}

fun interface BuildCancellation {
    fun isCancelled(): Boolean
}

interface CompilerBackend {
    val id: CompilerId
    fun isAvailable(): Boolean
    fun compile(request: CompilerRequest, cancellation: BuildCancellation): File
}

fun interface ArtifactValidator {
    fun isValid(file: File): Boolean
}

/**
 * Runs every installed backend concurrently. A backend wins only after its
 * output passes validation; a fast failure or an empty file never wins.
 *
 * Backend implementations must write to a backend-specific output directory
 * and periodically check cancellation. Unavailable backends are reported as
 * UNAVAILABLE rather than being represented by fake compiler executions.
 */
class ParallelCompilerRace(
    private val backends: List<CompilerBackend>,
    private val validator: ArtifactValidator
) {
    fun run(
        request: CompilerRequest,
        onAttempt: (CompilerAttempt) -> Unit = {}
    ): CompilerArtifact {
        require(backends.map { it.id }.distinct().size == backends.size) {
            "No se puede registrar un compilador dos veces."
        }
        val available = backends.sortedBy { it.id.ordinal }.filter { backend ->
            val installed = try { backend.isAvailable() } catch (_: Throwable) { false }
            if (!installed) onAttempt(CompilerAttempt(
                backend.id, CompilerAttempt.Status.UNAVAILABLE,
                "No está instalado o no se puede ejecutar en este Android."
            ))
            installed
        }
        require(available.isNotEmpty()) { "No hay ningún compilador disponible en el dispositivo." }

        val executor = Executors.newFixedThreadPool(available.size)
        val completion: CompletionService<CompilerArtifact> = ExecutorCompletionService(executor)
        val cancelled = AtomicBoolean(false)
        val futures = mutableListOf<Future<CompilerArtifact>>()
        val owners = mutableMapOf<Future<CompilerArtifact>, CompilerId>()
        val started = System.nanoTime()

        try {
            available.forEach { backend ->
                onAttempt(CompilerAttempt(backend.id, CompilerAttempt.Status.RUNNING, "Compilando en paralelo…"))
                val future = completion.submit(Callable {
                    val backendStart = System.nanoTime()
                    val output = backend.compile(request, BuildCancellation {
                        cancelled.get() || Thread.currentThread().isInterrupted
                    })
                    val elapsed = (System.nanoTime() - backendStart) / 1_000_000
                    if (!validator.isValid(output)) {
                        throw InvalidCompilerOutput(backend.id, "El resultado no supera la validación ELF/ARM64.")
                    }
                    CompilerArtifact(backend.id, output, elapsed)
                })
                futures += future
                owners[future] = backend.id
            }

            var completed = 0
            var lastFailure: Throwable? = null
            while (completed < futures.size) {
                val future = completion.take()
                completed++
                try {
                    val artifact = future.get()
                    cancelled.set(true)
                    futures.filter { it !== future }.forEach { it.cancel(true) }
                    onAttempt(CompilerAttempt(
                        artifact.compiler, CompilerAttempt.Status.WINNER,
                        "Primero en generar una biblioteca válida.",
                        artifact.elapsedMillis
                    ))
                    available.filter { it.id != artifact.compiler }.forEach { backend ->
                        onAttempt(CompilerAttempt(
                            backend.id, CompilerAttempt.Status.LOST_RACE,
                            "Cancelado al ganar " + artifact.compiler.name + "."
                        ))
                    }
                    return artifact
                } catch (error: ExecutionException) {
                    val cause = error.cause ?: error
                    lastFailure = cause
                    val owner = owners[future] ?: CompilerId.TINYCC
                    val invalid = cause is InvalidCompilerOutput
                    onAttempt(CompilerAttempt(
                        owner,
                        if (invalid) CompilerAttempt.Status.INVALID_OUTPUT else CompilerAttempt.Status.FAILED,
                        cause.message ?: cause.javaClass.simpleName
                    ))
                } catch (error: Throwable) {
                    lastFailure = error
                }
            }
            throw IllegalStateException(
                "Ningún compilador produjo una biblioteca válida. Tiempo total: " +
                    ((System.nanoTime() - started) / 1_000_000) + " ms.",
                lastFailure
            )
        } finally {
            cancelled.set(true)
            futures.forEach { it.cancel(true) }
            executor.shutdownNow()
        }
    }

    private class InvalidCompilerOutput(val compiler: CompilerId, message: String) : Exception(message)
}
