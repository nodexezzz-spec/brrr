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
#include <cerrno>
#include <cstdio>
#include <csignal>
#include <fcntl.h>
#include <unistd.h>
#include <sys/types.h>
#include <sys/wait.h>
#include <thread>
#include <chrono>
#include <atomic>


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
bool runTool(const std::vector<std::string>& args, int timeoutSeconds,
             const fs::path& logPath, std::string* outputLog) {
    if (args.empty()) {
        if (outputLog) *outputLog = "No se proporcionó ningún ejecutable.";
        return false;
    }
    std::vector<char*> argv;
    argv.reserve(args.size() + 1);
    for (const auto& arg : args) argv.push_back(const_cast<char*>(arg.c_str()));
    argv.push_back(nullptr);
    const pid_t pid = fork();
    if (pid < 0) {
        if (outputLog) *outputLog = "fork() falló al iniciar el compilador.";
        return false;
    }
    if (pid == 0) {
        const int logFd = open(logPath.c_str(), O_WRONLY | O_CREAT | O_TRUNC, 0600);
        if (logFd >= 0) {
            (void)dup2(logFd, STDOUT_FILENO);
            (void)dup2(logFd, STDERR_FILENO);
            close(logFd);
        }
        execv(args.front().c_str(), argv.data());
        const int execError = errno;
        dprintf(STDERR_FILENO, "execv('%s') failed: errno=%d (%s)\\n",
                args.front().c_str(), execError, std::strerror(execError));
        _exit(127);
    }
    const auto deadline = std::chrono::steady_clock::now() + std::chrono::seconds(timeoutSeconds);
    int status = 0;
    bool finished = false;
    while (std::chrono::steady_clock::now() < deadline) {
        const pid_t result = waitpid(pid, &status, WNOHANG);
        if (result == pid) { finished = true; break; }
        if (result < 0) break;
        std::this_thread::sleep_for(std::chrono::milliseconds(80));
    }
    if (!finished) {
        kill(pid, SIGTERM);
        waitpid(pid, &status, 0);
    }
    if (outputLog) {
        std::ifstream log(logPath, std::ios::binary);
        if (log) outputLog->assign(std::istreambuf_iterator<char>(log), std::istreambuf_iterator<char>());
        else *outputLog = "No se pudo abrir el archivo de diagnóstico del compilador.";
        if (!finished) outputLog->append("\\nERROR: tiempo de espera agotado; el proceso fue terminado.");
        else if (WIFSIGNALED(status)) outputLog->append("\\nERROR: el proceso terminó por señal ").append(std::to_string(WTERMSIG(status))).append(".");
        else if (WIFEXITED(status)) outputLog->append("\\nCódigo de salida: ").append(std::to_string(WEXITSTATUS(status))).append(".");
        if (outputLog->size() > 12000) {
            outputLog->erase(0, outputLog->size() - 12000);
            outputLog->insert(0, "[...salida anterior truncada...]\\n");
        }
    }
    return finished && WIFEXITED(status) && WEXITSTATUS(status) == 0;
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
        JNIEnv* env, jobject, jstring romPath, jstring romName, jstring filesPath,
        jobject assetManager, jstring nativeLibDir) {
    clearErrors();
    try {
        if (!romPath || !romName || !filesPath || !assetManager || !nativeLibDir) return toJava(env,"ERROR: Faltan datos de la ROM o del almacenamiento.");
        const char* romChars=env->GetStringUTFChars(romPath,nullptr);
        const char* nameChars = env->GetStringUTFChars(romName, nullptr);
        const char* pathChars = env->GetStringUTFChars(filesPath, nullptr);
        const char* libChars = env->GetStringUTFChars(nativeLibDir, nullptr);
        if (!romChars || !nameChars || !pathChars || !libChars) {
            if(romChars) env->ReleaseStringUTFChars(romPath,romChars);
            if (nameChars) env->ReleaseStringUTFChars(romName, nameChars);
            if (pathChars) env->ReleaseStringUTFChars(filesPath, pathChars);
            if (libChars) env->ReleaseStringUTFChars(nativeLibDir, libChars);
            return toJava(env, "ERROR: No se pudieron leer los datos de ruta.");
        }
        const fs::path romInputPath(romChars);
        const std::string name(nameChars);
        const fs::path base(pathChars);
        const fs::path nativeLibraries(libChars);
        env->ReleaseStringUTFChars(romPath, romChars);
        env->ReleaseStringUTFChars(romName, nameChars);
        env->ReleaseStringUTFChars(filesPath, pathChars);
        env->ReleaseStringUTFChars(nativeLibDir, libChars);

        installNativeCrashDiagnostics(base);
        setNativeStage(base, "Inicializando AssetManager");
        AAssetManager* manager = AAssetManager_fromJava(env, assetManager);
        if (!manager) return toJava(env, "ERROR: AssetManager no disponible.");
        // TinyCC is a fallback only. Do not initialize/build its runtime before
        // trying Zig/Clang: atcc_build_libtcc1() compiles every helper source and
        // was crashing the isolated process even when Zig could do the build.
        // Configure TinyCC lazily in the fallback block below.

        setNativeStage(base,"Leyendo ROM desde archivo (sin copia JNI)");
        std::error_code fileError; const auto romSize=fs::file_size(romInputPath,fileError);
        if(fileError || romSize<0x150 || romSize>32ULL*1024ULL*1024ULL) return toJava(env,"ERROR: La ROM no existe, es demasiado pequeña o supera 32 MiB.");
        std::vector<uint8_t> bytes(static_cast<size_t>(romSize)); std::ifstream romStream(romInputPath,std::ios::binary);
        if(!romStream || !romStream.read(reinterpret_cast<char*>(bytes.data()),static_cast<std::streamsize>(bytes.size()))) return toJava(env,"ERROR: No se pudo leer completamente el archivo ROM.");
        setNativeStage(base,"Cargando y validando ROM"); auto rom=gbrecomp::ROM::load_from_buffer(std::move(bytes),name);
        if (!rom) return toJava(env, "ERROR: GB Recompiled rechazó la ROM (cabecera o tamaño no válido).");

        gbrecomp::AnalyzerOptions analyzerOptions;
        // Mobile safety limits: the upstream defaults allow an unbounded
        // instruction walk and a second aggressive sweep over every ROM byte.
        // On-device this can exhaust the isolated process and Android kills it.
        analyzerOptions.analyze_all_banks = true;
        analyzerOptions.aggressive_scan = false;
        analyzerOptions.max_instructions = 150000;
        setNativeStage(base, "Analizando ROM (modo móvil limitado a 150000 instrucciones)");
        const auto analysis = gbrecomp::analyze(*rom, analyzerOptions);
        setNativeStage(base, "Análisis terminado; comprobando límites y preparando IR");
        if (analysis.instructions.size() >= analyzerOptions.max_instructions) {
            return toJava(env,
                "ERROR: El análisis alcanzó el límite seguro de 150000 instrucciones. "
                "No se generará un port incompleto. Esta ROM necesita un análisis segmentado.");
        }

        gbrecomp::ir::BuilderOptions builderOptions;
        builderOptions.emit_comments = false;
        gbrecomp::ir::IRBuilder builder(builderOptions);
        setNativeStage(base, "Construyendo representación intermedia IR");
        const auto program = builder.build(analysis, rom->name());

        const std::string prefix = safePrefix(fs::path(name).stem().string());
        const fs::path outputDir=base/"gameport-generated"/prefix; std::error_code cleanupError; fs::remove_all(outputDir,cleanupError);
        if(cleanupError) return toJava(env,"ERROR limpiando compilación anterior: "+cleanupError.message()); fs::create_directories(outputDir);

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

        // Construye la lista real de unidades C a partir de GeneratedOutput.
        // La estructura no expone un vector sourceFiles: incluye tres fuentes
        // principales y las fuentes adicionales marcadas como is_source.
        std::vector<std::string> sourceFiles;
        if (!generated.source_file.empty()) sourceFiles.push_back(generated.source_file);
        if (!generated.rom_data_file.empty()) sourceFiles.push_back(generated.rom_data_file);
        if (!generated.main_file.empty()) sourceFiles.push_back(generated.main_file);
        for (const auto& extra : generated.extra_files) {
            if (extra.is_source && !extra.filename.empty())
                sourceFiles.push_back(extra.filename);
        }
        if (sourceFiles.empty())
            return toJava(env, "ERROR: GB Recompiled no generó ningún archivo C compilable.");

        const fs::path runtimeInclude = base / "gameport-gbrt" / "include";
        if (!fs::exists(runtimeInclude / "gbrt.h"))
            return toJava(env, "ERROR: Falta el runtime header gbrt.h empaquetado en la app.");

        // Primero compiten los toolchains Android ARM64 instalados en el directorio privado.
        // TinyCC queda como último recurso integrado si ninguno produce un ELF válido.
        auto isValidArm64SharedObject=[](const fs::path& path){std::error_code ec;if(!fs::is_regular_file(path,ec)||ec)return false;uint64_t size=fs::file_size(path,ec);if(ec||size<sizeof(Elf64_Ehdr)||size>512ULL*1024ULL*1024ULL)return false;std::ifstream in(path,std::ios::binary);Elf64_Ehdr h{};if(!in.read(reinterpret_cast<char*>(&h),sizeof(h)))return false;if(std::memcmp(h.e_ident,ELFMAG,SELFMAG)||h.e_ident[EI_CLASS]!=ELFCLASS64||h.e_ident[EI_DATA]!=ELFDATA2LSB||h.e_type!=ET_DYN||h.e_machine!=EM_AARCH64||h.e_phentsize!=sizeof(Elf64_Phdr)||!h.e_phnum||h.e_phnum>4096)return false;uint64_t end=static_cast<uint64_t>(h.e_phoff)+static_cast<uint64_t>(h.e_phnum)*sizeof(Elf64_Phdr);if(end>size)return false;in.seekg(static_cast<std::streamoff>(h.e_phoff));bool load=false,dynamic=false;for(uint16_t i=0;i<h.e_phnum;i++){Elf64_Phdr p{};if(!in.read(reinterpret_cast<char*>(&p),sizeof(p)))return false;if(p.p_offset>size||p.p_filesz>size-p.p_offset||p.p_memsz<p.p_filesz)return false;if(p.p_type==PT_LOAD)load=true;if(p.p_type==PT_DYNAMIC)dynamic=true;}return load&&dynamic;};

        const fs::path toolchains = base / "toolchains";
        const fs::path zig = nativeLibraries / "libzig.so";
        const fs::path cckit = base / "gameport-cckit";
        const fs::path clangInclude = cckit / "clang/include";
        const fs::path sysroot = cckit / "sysroot";
        const fs::path apiLibs = sysroot / "usr/lib/aarch64-linux-android/30";
        const fs::path builtins = cckit / "clang/lib/libclang_rt.builtins-aarch64-android.a";
        const std::string target = "aarch64-linux-android30";
        fs::path objectPath;
        std::string winningCompiler;
        size_t compiledFiles = 0;
        std::string externalCompilerFailure;

        if (fs::is_regular_file(zig) && access(zig.c_str(), X_OK) == 0 &&
            fs::is_regular_file(clangInclude / "stddef.h") &&
            fs::is_regular_file(apiLibs / "crtbegin_so.o") &&
            fs::is_regular_file(builtins)) {
            setNativeStage(base, "Compilando C con Zig/Clang ARM64 incluido");
            const fs::path compilerDir=outputDir/"compiler-Zig-Clang"; fs::remove_all(compilerDir); fs::create_directories(compilerDir);
            std::vector<fs::path> objects;
            bool compileOk = true;
            for (size_t i = 0; i < sourceFiles.size(); ++i) {
                const fs::path sourcePath = outputDir / sourceFiles[i];
                if (!fs::is_regular_file(sourcePath)) { compileOk = false; break; }
                const fs::path object = compilerDir / ("unit-" + std::to_string(i) + ".o");
                std::vector<std::string> command = {
                    zig.string(), "clang", "-target", target, "-O1", "-fPIC", "-fno-strict-aliasing", "-fsigned-char", "-Wno-return-type", "-Wno-unused-label", "-fvisibility=hidden", "-nostdinc",
                    "-isystem", clangInclude.string(),
                    "-isystem", (sysroot / "usr/include").string(),
                    "-isystem", (sysroot / "usr/include/aarch64-linux-android").string(),
                    "-I", runtimeInclude.string(), "-I", outputDir.string(),
                    "-Dmain=SDL_main", "-c", sourcePath.string(), "-o", object.string()
                };
                std::string compilerLog;
                const fs::path compilerLogPath = compilerDir / ("clang-" + std::to_string(i) + ".log");
                if (!runTool(command, 180, compilerLogPath, &compilerLog)) {
                    compileOk = false;
                    externalCompilerFailure = "Zig/Clang falló al compilar " + sourcePath.filename().string() +
                        ". Registro: " + (compilerLog.empty() ? "(sin salida; posible fallo al ejecutar libzig.so)" : compilerLog);
                    break;
                }
                objects.push_back(object);
                ++compiledFiles;
            }
            if (compileOk && objects.size() == sourceFiles.size()) {
                setNativeStage(base, "Enlazando libmain.so con Zig LLD y sysroot Android");
                std::vector<std::string> link = {
                    zig.string(), "ld.lld", "--threads=1", "-EL", "--fix-cortex-a53-843419",
                    "-z", "now", "-z", "relro", "--hash-style=gnu", "--eh-frame-hdr",
                    "-m", "aarch64linux", "-shared", "-z", "max-page-size=16384",
                    "-Bsymbolic", "-soname", "libmain.so", "-o",
                    (compilerDir / "libmain.so").string(),
                    (apiLibs / "crtbegin_so.o").string()
                };
                for (const auto& object : objects) link.push_back(object.string());
                link.insert(link.end(), {
                    "-L" + nativeLibraries.string(), "-lgameport-native",
                    "-L" + apiLibs.string(), "-L" + (cckit / "clang/lib").string(),
                    "-lclang_rt.builtins-aarch64-android", "-ldl", "-lc", "-lm",
                    (apiLibs / "crtend_so.o").string()
                });
                std::string linkerLog;
                const fs::path linkerLogPath = compilerDir / "linker.log";
                if (runTool(link, 180, linkerLogPath, &linkerLog) &&
                    isValidArm64SharedObject(compilerDir / "libmain.so")) {
                    objectPath = compilerDir / "libmain.so";
                    winningCompiler = "Zig/Clang + LLD";
                } else {
                    externalCompilerFailure = "Zig/Clang compiló " + std::to_string(objects.size()) +
                        " unidades, pero LLD no generó un ELF ARM64 válido. Registro: " +
                        (linkerLog.empty() ? "(sin salida)" : linkerLog);
                }
            }
            if (objectPath.empty()) {
                __android_log_print(ANDROID_LOG_WARN, "GamePortRace", "Bundled Zig/Clang failed; using TinyCC fallback: %s", externalCompilerFailure.c_str());
            }
        } else {
            externalCompilerFailure = "Zig/Clang no está listo. Comprueba: " + zig.string() +
                " ejecutable=" + (access(zig.c_str(), X_OK) == 0 ? "sí" : "no") +
                "; include=" + (fs::exists(clangInclude / "stddef.h") ? "sí" : "no") +
                "; crtbegin=" + (fs::exists(apiLibs / "crtbegin_so.o") ? "sí" : "no") +
                "; builtins=" + (fs::exists(builtins) ? "sí" : "no");
            __android_log_print(ANDROID_LOG_WARN, "GamePortRace", "%s", externalCompilerFailure.c_str());
        }

        if (objectPath.empty()) {
            setNativeStage(base, "Preparando TinyCC como último recurso");
            atcc_set_asset_manager(manager);
            atcc_set_libtcc1_src_path("gameport_tcc/libtcc1_src");
            atcc_set_include_path("gameport_tcc/include");
            const fs::path tccRuntime = base / "gameport-tcc";
            const fs::path tccLib = tccRuntime / "lib";
            fs::create_directories(tccLib);
            // libtcc_ext concatenates DEST_PATH + archive name.
            std::string tccLibPath = tccLib.string();
            if (tccLibPath.empty() || tccLibPath.back() != '/') tccLibPath.push_back('/');
            atcc_set_libtcc1_dest_path(tccLibPath.c_str());
            atcc_set_libtcc1_obj_path(tccLib.c_str());
            atcc_set_error_func(nullptr, tccError);
            compiledFiles = 0;
            setNativeStage(base, "Creando estado TinyCC y runtime libtcc1");
            TCCState* state = atcc_new();
            if (!state) return toJava(env, "ERROR: TinyCC no pudo crear el compilador de último recurso. " + errors());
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
            setNativeStage(base, "Compilando fuentes C con TinyCC (último recurso)");
            compiledFiles = 0;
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
            setNativeStage(base, "Enlazando libmain.so con TinyCC y runtime SDL2/GBRT");
            objectPath = outputDir / "libmain.so";
            if (failure.empty() && tcc_output_file(state, objectPath.c_str()) < 0)
                failure = "TinyCC no pudo enlazar libmain.so con el runtime Android. " + errors();
            tcc_delete(state);
            if (!failure.empty()) return toJava(env, "ERROR compilando el C del juego: " + failure +
                (externalCompilerFailure.empty() ? "" : "\\n\\nFALLO DEL COMPILADOR PRINCIPAL:\\n" + externalCompilerFailure));
            winningCompiler = "TinyCC";
        }

        setNativeStage(base, "Validando biblioteca ELF ARM64");
        if (!isValidArm64SharedObject(objectPath))
            return toJava(env, "ERROR: Ningún compilador produjo una biblioteca ELF ARM64 compartida válida.");
        setNativeStage(base, "Compilación nativa completada");
        return toJava(env,
            "RECOMPILACIÓN Y COMPILACIÓN C COMPLETADAS\n"
            "Compilador ganador: " + winningCompiler + "\n"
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
