package gameport.engine.pipeline

import gameport.engine.model.BuildLog
import gameport.engine.model.BuildResult
import gameport.engine.model.BuildStage

class Pipeline(private val stages: List<Stage>) {
    fun run(
        initial: PipelineContext,
        onLog: (BuildLog) -> Unit = {}
    ): BuildResult {
        var context=initial
        var activeStage=BuildStage.INGEST
        return try {
            for(stage in stages){activeStage=stage.name;val output=stage.execute(context,onLog);context=output.context}
            BuildResult(success = true, logs = context.logs)
        } catch (failure: Exception) {
            val entry = BuildLog(
                stage = activeStage,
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
