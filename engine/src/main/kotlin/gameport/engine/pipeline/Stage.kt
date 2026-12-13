package gameport.engine.pipeline

import gameport.engine.model.BuildLog
import gameport.engine.model.BuildRequest
import gameport.engine.model.BuildStage
import java.nio.file.Path

data class PipelineContext(
    val request: BuildRequest,
    val workspace: Path,
    val values: Map<String, String> = emptyMap(),
    val logs: List<BuildLog> = emptyList()
)

data class StageOutput(
    val context: PipelineContext,
    val completedStage: BuildStage
)

interface Stage {
    val name: BuildStage
    fun execute(context: PipelineContext, log: (BuildLog) -> Unit): StageOutput
}
