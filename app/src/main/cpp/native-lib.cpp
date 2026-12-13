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

namespace fs = std::filesystem;

namespace {
std::mutex gErrorMutex;
std::string gErrors;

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
Java_com_nodex_gameportstudio_TccTestService_runTccSmokeTest(
        JNIEnv* env, jobject, jobject, jstring filesPath) {
    clearErrors();
    TCCState* state = nullptr;
    try {
        const char* base = env->GetStringUTFChars(filesPath, nullptr);
        if (!base) return toJava(env, "ERROR: No se pudo obtener el almacenamiento privado.");
        const fs::path runtimeDir = fs::path(base) / "gameport-tcc-smoke";
        env->ReleaseStringUTFChars(filesPath, base);
        fs::create_directories(runtimeDir);

        __android_log_print(ANDROID_LOG_INFO, "GamePortTCC", "Smoke 1/4: creando estado TinyCC sin extension libtcc1");
        // Important: atcc_new() implicitly builds libtcc1 when its archive is
        // missing. That path needs Android AssetManager and configured runtime
        // paths, and is intentionally not part of this minimal compiler test.
        // tcc_new() is sufficient for compiling a plain C translation unit to
        // an object file and isolates the core compiler from libtcc1 packaging.
        state = tcc_new();
        if (!state) return toJava(env, "ERROR: tcc_new no pudo crear el compilador.");
        tcc_set_error_func(state, nullptr, tccError);

        const char* source =
            "static int add_values(int a, int b) { return a + b; }\n"
            "int gameport_smoke_test(void) { return add_values(19, 23); }\n";
        const fs::path objectPath = runtimeDir / "smoke-test.o";
        std::string failure;

        __android_log_print(ANDROID_LOG_INFO, "GamePortTCC", "Smoke 2/4: seleccionando salida OBJ");
        if (tcc_set_output_type(state, TCC_OUTPUT_OBJ) < 0)
            failure = "tcc_set_output_type(TCC_OUTPUT_OBJ) falló.";
        else {
            __android_log_print(ANDROID_LOG_INFO, "GamePortTCC", "Smoke 3/4: compilando C de prueba");
            if (tcc_compile_string(state, source) < 0)
                failure = "TinyCC no pudo compilar el C de prueba.";
        }
        if (failure.empty()) {
            __android_log_print(ANDROID_LOG_INFO, "GamePortTCC", "Smoke 4/4: escribiendo objeto ELF");
            if (tcc_output_file(state, objectPath.c_str()) < 0)
                failure = "TinyCC no pudo escribir el objeto de prueba.";
        }
        tcc_delete(state);
        state = nullptr;

        if (!failure.empty()) {
            const std::string detail = errors();
            return toJava(env, "ERROR: " + failure + (detail.empty() ? "" : "\n" + detail));
        }
        if (!fs::is_regular_file(objectPath) || fs::file_size(objectPath) < 64)
            return toJava(env, "ERROR: TinyCC no generó un objeto válido.");

        std::ifstream objectFile(objectPath, std::ios::binary);
        unsigned char ident[EI_NIDENT]{};
        objectFile.read(reinterpret_cast<char*>(ident), EI_NIDENT);
        if (!objectFile || std::memcmp(ident, ELFMAG, SELFMAG) != 0 ||
            ident[EI_CLASS] != ELFCLASS64 || ident[EI_DATA] != ELFDATA2LSB)
            return toJava(env, "ERROR: TinyCC generó un objeto que no tiene cabecera ELF64 little-endian.");

        __android_log_print(ANDROID_LOG_INFO, "GamePortTCC", "Smoke test: compilación OBJ correcta");
        return toJava(env,
            "TINYCC CORE ARM64 OK\n"
            "C compilado a objeto ELF64.\n"
            "Esta prueba no prepara libtcc1 ni enlaza el runtime del juego.");
    } catch (const std::exception& e) {
        if (state) tcc_delete(state);
        return toJava(env, std::string("ERROR nativo en la prueba TinyCC: ") + e.what());
    } catch (...) {
        if (state) tcc_delete(state);
        return toJava(env, "ERROR nativo desconocido durante la prueba TinyCC.");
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

        AAssetManager* manager = AAssetManager_fromJava(env, assetManager);
        if (!manager) return toJava(env, "ERROR: AssetManager no disponible.");
        atcc_set_asset_manager(manager);
        atcc_set_libtcc1_src_path("gameport_tcc/libtcc1_src");
        atcc_set_include_path("gameport_tcc/include");
        const fs::path tccRuntime = base / "gameport-tcc";
        const fs::path tccLib = tccRuntime / "lib";
        fs::create_directories(tccLib);
        atcc_set_libtcc1_dest_path(tccLib.c_str());
        atcc_set_libtcc1_obj_path(tccLib.c_str());
        atcc_set_error_func(nullptr, tccError);
        if (atcc_build_libtcc1() != 0)
            return toJava(env, "ERROR preparando TinyCC: " + errors());

        auto rom = gbrecomp::ROM::load_from_buffer(std::move(bytes), name);
        if (!rom) return toJava(env, "ERROR: GB Recompiled rechazó la ROM (cabecera o tamaño no válido).");

        gbrecomp::AnalyzerOptions analyzerOptions;
        analyzerOptions.analyze_all_banks = true;
        analyzerOptions.aggressive_scan = true;
        const auto analysis = gbrecomp::analyze(*rom, analyzerOptions);

        gbrecomp::ir::BuilderOptions builderOptions;
        builderOptions.emit_comments = false;
        gbrecomp::ir::IRBuilder builder(builderOptions);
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

        const auto generated = gbrecomp::codegen::generate_output(
            program, rom->data(), rom->size(), generatorOptions);
        if (!gbrecomp::codegen::write_output(generated, outputDir.string()))
            return toJava(env, "ERROR: No se pudieron guardar los archivos C generados.");

        const fs::path runtimeInclude = base / "gameport-gbrt" / "include";
        if (!fs::exists(runtimeInclude / "gbrt.h"))
            return toJava(env, "ERROR: Falta el runtime header gbrt.h empaquetado en la app.");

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

        const fs::path objectPath = outputDir / "libmain.so";
        if (failure.empty() && tcc_output_file(state, objectPath.c_str()) < 0)
            failure = "TinyCC no pudo enlazar libmain.so con el runtime Android. " + errors();
        tcc_delete(state);

        if (!failure.empty()) return toJava(env, "ERROR compilando el C del juego: " + failure);
        if (!fs::is_regular_file(objectPath) || fs::file_size(objectPath) < 4096)
            return toJava(env, "ERROR: TinyCC no generó una biblioteca compartida válida.");
        std::ifstream elfFile(objectPath, std::ios::binary);
        Elf64_Ehdr elfHeader{};
        elfFile.read(reinterpret_cast<char*>(&elfHeader), sizeof(elfHeader));
        if (!elfFile || std::memcmp(elfHeader.e_ident, ELFMAG, SELFMAG) != 0 ||
            elfHeader.e_ident[EI_CLASS] != ELFCLASS64 || elfHeader.e_machine != EM_AARCH64 || elfHeader.e_type != ET_DYN)
            return toJava(env, "ERROR: TinyCC produjo un archivo que no es una biblioteca ELF ARM64 compartida.");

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
