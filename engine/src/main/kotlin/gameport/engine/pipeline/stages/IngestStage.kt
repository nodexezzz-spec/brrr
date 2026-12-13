package gameport.engine.pipeline.stages

import gameport.engine.model.BuildLog
import gameport.engine.model.BuildStage
import gameport.engine.model.SourceKind
import gameport.engine.pipeline.PipelineContext
import gameport.engine.pipeline.Stage
import gameport.engine.pipeline.StageOutput
import java.nio.file.Files

class IngestStage : Stage {
    override val name = BuildStage.INGEST

    override fun execute(context: PipelineContext, log: (BuildLog) -> Unit): StageOutput {
        val source = context.request.source
        require(Files.exists(source)) { "No se encuentra el archivo de entrada: $source" }
        require(Files.isReadable(source)) { "No se puede leer el archivo de entrada." }

        when (context.request.sourceKind) {
            SourceKind.GBDK_PROJECT -> {
                require(Files.isDirectory(source) || (Files.isRegularFile(source) && source.fileName.toString().endsWith(".c", true))) {
                    "La fuente GBDK debe ser una carpeta de proyecto o un archivo C."
                }
            }
            SourceKind.GAME_BOY_ROM -> {
                require(source.fileName.toString().endsWith(".gb", true) ||
                    source.fileName.toString().endsWith(".gbc", true)) {
                    "Selecciona un archivo .gb o .gbc."
                }
                require(Files.size(source) >= 0x150) { "El archivo es demasiado pequeño para ser una ROM GB válida." }
            }
        }

        val entry = BuildLog(name, "Fuente validada: ${source.fileName}")
        log(entry)
        return StageOutput(
            context.copy(
                values = context.values + ("sourcePath" to source.toAbsolutePath().toString()),
                logs = context.logs + entry
            ),
            name
        )
    }
}
