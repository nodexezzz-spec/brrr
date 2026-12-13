package gameport.engine.model

import java.nio.file.Path

enum class SourceKind { GBDK_PROJECT, GAME_BOY_ROM }

enum class BuildStage {
    INGEST, TRANSLATE, NATIVE_BUILD, PACKAGE, SIGN, COMPLETE
}

data class BuildRequest(
    val source: Path,
    val sourceKind: SourceKind,
    val outputDirectory: Path,
    val applicationId: String
)

data class BuildLog(
    val stage: BuildStage,
    val message: String,
    val isError: Boolean = false
)

data class BuildArtifact(
    val file: Path,
    val mediaType: String,
    val signed: Boolean
)

data class BuildResult(
    val success: Boolean,
    val artifact: BuildArtifact? = null,
    val logs: List<BuildLog> = emptyList(),
    val error: String? = null
)
