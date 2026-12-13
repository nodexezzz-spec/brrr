#include <jni.h>
#include <android/asset_manager_jni.h>
#include <android/log.h>
#include <tcc/libtcc_ext.h>

#include "recompiler/rom.h"
#include "recompiler/analyzer.h"
#include "recompiler/ir/ir_builder.h"
#include "recompiler/codegen/c_emitter.h"

#include <string>
#include <vector>
#include <mutex>
#include <fstream>
#include <filesystem>
#include <algorithm>
#include <cctype>
#include <exception>
#include <elf.h>
#include <cstring>
#include <csignal>
#include <fcntl.h>
#include <unistd.h>

namespace fs = std::filesystem;

namespace {
std::mutex gErrorMutex;
std::string gErrors;
volatile sig_atomic_t gFatalSignal = 0;
char gStatusPath[1024] = {};
char gCurrentStage[256] = "inicio";

void fatalNativeSignal(int signalNumber) {
    gFatalSignal = signalNumber;
    if (gStatusPath[0] != '\0') {
        const int fd = open(gStatusPath, O_WRONLY | O_CREAT | O_TRUNC, 0600);
        if (fd >= 0) {
            const char prefix[] = "NATIVE_CRASH: señal fatal; etapa=";
            (void)write(fd, prefix, sizeof(prefix) - 1);
            size_t length = 0;
            while (length < sizeof(gCurrentStage) && gCurrentStage[length] != '\0') ++length;
            if (length) (void)write(fd, gCurrentStage, length);
            const char suffix[] = "\n";
            (void)write(fd, suffix, sizeof(suffix) - 1);
            (void)close(fd);
        }
    }
    _exit(128 + signalNumber);
}

void installNativeCrashDiagnostics(const fs::path& base) {
    const std::string statusPath = (base / "gameport-native-status.txt").string();
    const size_t count = std::min(statusPath.size(), sizeof(gStatusPath) - 1);
    std::memcpy(gStatusPath, statusPath.data(), count);
    gStatusPath[count] = '\0';
    struct sigaction action{};
    action.sa_handler = fatalNativeSignal;
    sigemptyset(&action.sa_mask);
    action.sa_flags = SA_RESETHAND;
    sigaction(SIGSEGV, &action, nullptr);
    sigaction(SIGABRT, &action, nullptr);
    sigaction(SIGBUS, &action, nullptr);
    sigaction(SIGILL, &action, nullptr);
    sigaction(SIGFPE, &action, nullptr);
}

void setNativeStage(const fs::path& base, const char* stage) {
    size_t i = 0;
    while (i < sizeof(gCurrentStage) - 1 && stage[i] != '\0') {
        gCurrentStage[i] = stage[i];
        ++i;
    }
    gCurrentStage[i] = '\0';
    const int fd = open((base / "gameport-native-status.txt").c_str(),
                        O_WRONLY | O_CREAT | O_TRUNC, 0600);
    if (fd >= 0) {
        (void)write(fd, gCurrentStage, i);
        const char newline = '\n';
        (void)write(fd, &newline, 1);
        (void)close(fd);
    }
}

void tccError(void*, const char* message) {
    std::lock_guard<std::mutex> lock(gErrorMutex);
    if (message) gErrors.append(message).append("\n");
}
void clearErrors() {
    std::lock_guard<std::mutex> lock(gErrorMutex);
    gErrors.clear();
}
std::string errors() {
    std::lock_guard<std::mutex> lock(gErrorMutex);
    return gErrors;
}
jstring toJava(JNIEnv* env, const std::string& value) {
    return env->NewStringUTF(value.c_str());
}
std::string safePrefix(const std::string& name) {
    std::string out;
    for (unsigned char c : name) out.push_back(std::isalnum(c) ? static_cast<char>(c) : '_');
    if (out.empty()) out = "game";
    if (std::isdigit(static_cast<unsigned char>(out.front()))) out.insert(out.begin(), '_');
    return out;
}
bool writeText(const fs::path& path, const std::string& value) {
    std::ofstream stream(path, std::ios::binary | std::ios::trunc);
    if (!stream) return false;
    stream.write(value.data(), static_cast<std::streamsize>(value.size()));
    return stream.good();
}
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_nodex_gameportstudio_PortBuildService_runGbRecompilerAndCompile(
        JNIEnv* env, jobject, jbyteArray romArray, jstring romName, jstring filesPath,
        jobject assetManager, jstring nativeLibDir) {
    clearErrors();
    try {
        if (!romArray || !romName || !filesPath || !assetManager || !nativeLibDir)
            return toJava(env, "ERROR: Faltan datos de la ROM o del almacenamiento.");
        const jsize length = env->GetArrayLength(romArray);
        if (length < 0x150) return toJava(env, "ERROR: ROM demasiado pequeña.");
        std::vector<uint8_t> bytes(static_cast<size_t>(length));
        env->GetByteArrayRegion(romArray, 0, length, reinterpret_cast<jbyte*>(bytes.data()));
        if (env->ExceptionCheck()) return toJava(env, "ERROR: No se pudo copiar la ROM a código nativo.");

        const char* nameChars = env->GetStringUTFChars(romName, nullptr);
        const char* pathChars = env->GetStringUTFChars(filesPath, nullptr);
        const char* libChars = env->GetStringUTFChars(nativeLibDir, nullptr);
        if (!nameChars || !pathChars || !libChars) {
            if (nameChars) env->ReleaseStringUTFChars(romName, nameChars);
            if (pathChars) env->ReleaseStringUTFChars(filesPath, pathChars);
            if (libChars) env->ReleaseStringUTFChars(nativeLibDir, libChars);
            return toJava(env, "ERROR: No se pudieron leer los datos de ruta.");
        }
        const std::string name(nameChars);
        const fs::path base(pathChars);
        const fs::path nativeLibraries(libChars);
        env->ReleaseStringUTFChars(romName, nameChars);
        env->ReleaseStringUTFChars(filesPath, pathChars);
        env->ReleaseStringUTFChars(nativeLibDir, libChars);

        installNativeCrashDiagnostics(base);
        setNativeStage(base, "Inicializando AssetManager");
        AAssetManager* manager = AAssetManager_fromJava(env, assetManager);
        if (!manager) return toJava(env, "ERROR: AssetManager no disponible.");
        setNativeStage(base, "Preparando runtime TinyCC");
        atcc_set_asset_manager(manager);
        atcc_set_libtcc1_src_path("gameport_tcc/libtcc1_src");
        atcc_set_include_path("gameport_tcc/include");
        const fs::path tccRuntime = base / "gameport-tcc";
        const fs::path tccLib = tccRuntime / "lib";
        fs::create_directories(tccLib);
        // libtcc_ext expects DEST_PATH to end in a separator when it checks
        // for the existing libtcc1 archive (it concatenates the filename).
        std::string tccLibPath = tccLib.string();
        if (tccLibPath.empty() || tccLibPath.back() != '/') tccLibPath.push_back('/');
        atcc_set_libtcc1_dest_path(tccLibPath.c_str());
        atcc_set_libtcc1_obj_path(tccLib.c_str());
        atcc_set_error_func(nullptr, tccError);
        if (atcc_build_libtcc1() != 0)
            return toJava(env, "ERROR preparando TinyCC: " + errors());

        setNativeStage(base, "Cargando y validando ROM");
        auto rom = gbrecomp::ROM::load_from_buffer(std::move(bytes), name);
        if (!rom) return toJava(env, "ERROR: GB Recompiled rechazó la ROM (cabecera o tamaño no válido).");

        gbrecomp::AnalyzerOptions analyzerOptions;
        analyzerOptions.analyze_all_banks = true;
        analyzerOptions.aggressive_scan = true;
        setNativeStage(base, "Analizando bancos y funciones de la ROM");
        const auto analysis = gbrecomp::analyze(*rom, analyzerOptions);

        gbrecomp::ir::BuilderOptions builderOptions;
        builderOptions.emit_comments = false;
        gbrecomp::ir::IRBuilder builder(builderOptions);
        setNativeStage(base, "Construyendo representación intermedia IR");
        const auto program = builder.build(analysis, rom->name());

        const std::string prefix = safePrefix(fs::path(name).stem().string());
        const fs::path outputDir = base / "gameport-generated" / prefix;
        fs::create_directories(outputDir);

        gbrecomp::codegen::GeneratorOptions generatorOptions;
        generatorOptions.output_prefix = prefix;
        generatorOptions.output_dir = outputDir.string();
        generatorOptions.emit_comments = false;
        generatorOptions.emit_main_entry_point = true;
        generatorOptions.emit_cmake = false;
        generatorOptions.parallel_codegen_jobs = 1;

        setNativeStage(base, "Generando archivos C");
        const auto generated = gbrecomp::codegen::generate_output(
            program, rom->data(), rom->size(), generatorOptions);
        if (!gbrecomp::codegen::write_output(generated, outputDir.string()))
            return toJava(env, "ERROR: No se pudieron guardar los archivos C generados.");

        const fs::path runtimeInclude = base / "gameport-gbrt" / "include";
        if (!fs::exists(runtimeInclude / "gbrt.h"))
            return toJava(env, "ERROR: Falta el runtime header gbrt.h empaquetado en la app.");

        setNativeStage(base, "Inicializando TinyCC para el juego");
        TCCState* state = atcc_new();
        if (!state) return toJava(env, "ERROR: TinyCC no pudo crear el compilador del juego. " + errors());
        std::string failure;
        if (tcc_add_include_path(state, runtimeInclude.c_str()) < 0)
            failure = "TinyCC no pudo añadir las cabeceras del runtime GB.";
        if (failure.empty() && tcc_add_include_path(state, outputDir.c_str()) < 0)
            failure = "TinyCC no pudo añadir la carpeta de código generado.";
        if (failure.empty() && tcc_set_output_type(state, TCC_OUTPUT_DLL) < 0)
            failure = "TinyCC no pudo seleccionar salida de biblioteca compartida.";
        if (failure.empty()) {
            tcc_define_symbol(state, "main", "SDL_main");
            if (tcc_add_library_path(state, nativeLibraries.c_str()) < 0)
                failure = "TinyCC no pudo añadir la carpeta de bibliotecas Android.";
        }
        if (failure.empty() && tcc_add_library(state, "gameport-native") < 0)
            failure = "TinyCC no pudo enlazar el runtime GamePort/GBRT: " + errors();

        std::vector<std::string> sourceFiles;
        if (!generated.source_file.empty()) sourceFiles.push_back(generated.source_file);
        if (!generated.main_file.empty()) sourceFiles.push_back(generated.main_file);
        if (!generated.rom_data_file.empty()) sourceFiles.push_back(generated.rom_data_file);
        for (const auto& extra : generated.extra_files)
            if (extra.is_source) sourceFiles.push_back(extra.filename);

        setNativeStage(base, "Compilando fuentes C del juego");
        size_t compiledFiles = 0;
        for (const auto& file : sourceFiles) {
            if (!failure.empty()) break;
            const fs::path sourcePath = outputDir / file;
            if (!fs::is_regular_file(sourcePath)) {
                failure = "No existe un archivo fuente generado: " + file;
                break;
            }
            if (tcc_add_file(state, sourcePath.c_str()) < 0) {
                failure = "TinyCC no pudo compilar " + file + ". " + errors();
                break;
            }
            ++compiledFiles;
        }

        setNativeStage(base, "Enlazando libmain.so con runtime SDL2/GBRT");
        const fs::path objectPath = outputDir / "libmain.so";
        if (failure.empty() && tcc_output_file(state, objectPath.c_str()) < 0)
            failure = "TinyCC no pudo enlazar libmain.so con el runtime Android. " + errors();
        tcc_delete(state);

        if (!failure.empty()) return toJava(env, "ERROR compilando el C del juego: " + failure);
        setNativeStage(base, "Validando biblioteca ELF ARM64");
        if (!fs::is_regular_file(objectPath) || fs::file_size(objectPath) < 4096)
            return toJava(env, "ERROR: TinyCC no generó una biblioteca compartida válida.");
        std::ifstream elfFile(objectPath, std::ios::binary);
        Elf64_Ehdr elfHeader{};
        elfFile.read(reinterpret_cast<char*>(&elfHeader), sizeof(elfHeader));
        if (!elfFile || std::memcmp(elfHeader.e_ident, ELFMAG, SELFMAG) != 0 ||
            elfHeader.e_ident[EI_CLASS] != ELFCLASS64 || elfHeader.e_machine != EM_AARCH64 || elfHeader.e_type != ET_DYN)
            return toJava(env, "ERROR: TinyCC produjo un archivo que no es una biblioteca ELF ARM64 compartida.");

        setNativeStage(base, "Compilación nativa completada");
        return toJava(env,
            "RECOMPILACIÓN Y COMPILACIÓN C COMPLETADAS\n"
            "ROM: " + rom->name() + "\n"
            "Bancos: " + std::to_string(rom->bank_count()) + "\n"
            "Funciones detectadas: " + std::to_string(analysis.stats.total_functions) + "\n"
            "Bloques IR: " + std::to_string(program.blocks.size()) + "\n"
            "Archivos C compilados: " + std::to_string(compiledFiles) + "\n"
            "Biblioteca ARM64 enlazada: " + objectPath.string() + "\n\n"
            "PORT_LINKED|" + objectPath.string());
    } catch (const std::exception& e) {
        return toJava(env, std::string("ERROR nativo: ") + e.what());
    } catch (...) {
        return toJava(env, "ERROR nativo desconocido durante la recompilación.");
    }
}
