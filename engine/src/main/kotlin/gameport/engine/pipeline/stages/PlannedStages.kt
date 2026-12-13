package gameport.engine.pipeline.stages

import gameport.engine.model.BuildLog
import gameport.engine.model.BuildStage
import gameport.engine.pipeline.PipelineContext
import gameport.engine.pipeline.Stage
import gameport.engine.pipeline.StageOutput

/**
 * Explicit placeholders: these stages must not report success until their
 * native build/package/sign implementations are connected and verified.
 */
abstract class NotYetImplementedStage(
    final override val name: BuildStage,
    private val explanation: String
) : Stage {
    override fun execute(context: PipelineContext, log: (BuildLog) -> Unit): StageOutput {
        throw UnsupportedOperationException(explanation)
    }
}

class TranslateStage : NotYetImplementedStage(
    BuildStage.TRANSLATE,
    "La traducción ROM → C aún no está implementada en este pipeline."
)

class NativeBuildStage : NotYetImplementedStage(
    BuildStage.NATIVE_BUILD,
    "La compilación nativa del módulo engine aún no está conectada al backend Android."
)

class PackageStage : NotYetImplementedStage(
    BuildStage.PACKAGE,
    "El empaquetado debe conectarse al generador APK existente antes de usarse aquí."
)

class SignStage : NotYetImplementedStage(
    BuildStage.SIGN,
    "La firma debe conectarse al firmador local existente antes de usarse aquí."
)
