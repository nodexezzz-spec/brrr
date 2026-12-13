package gameport.engine.pipeline

import gameport.engine.model.BuildLog
import gameport.engine.model.BuildResult
import gameport.engine.model.BuildStage

class Pipeline(private val stages: List<Stage>) {
    fun run(
        initial: PipelineContext,
        onLog: (BuildLog) -> Unit = {}
    ): BuildResult {
        var context = initial
        return try {
            for (stage in stages) {
                val output = stage.execute(context, onLog)
                context = output.context
            }
            BuildResult(success = true, logs = context.logs)
        } catch (failure: Exception) {
            val entry = BuildLog(
                stage = stages.firstOrNull { it.name != BuildStage.COMPLETE }?.name
                    ?: BuildStage.INGEST,
                message = failure.message ?: failure.javaClass.simpleName,
                isError = true
            )
            onLog(entry)
            BuildResult(
                success = false,
                logs = context.logs + entry,
                error = entry.message
            )
        }
    }
}
