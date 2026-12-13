#include <jni.h>
#include <android/asset_manager_jni.h>
#include <android/log.h>
#include <tcc/libtcc_ext.h>
#include <string>
#include <filesystem>
#include <fstream>
#include <cstring>
#include <exception>
#include <elf.h>

namespace fs = std::filesystem;

namespace {
void tccLog(const char* message) {
    __android_log_print(ANDROID_LOG_INFO, "GamePortTCC", "%s", message);
}
void tccError(void*, const char* message) {
    if (message) __android_log_print(ANDROID_LOG_ERROR, "GamePortTCC", "%s", message);
}
jstring toJava(JNIEnv* env, const std::string& value) {
    return env->NewStringUTF(value.c_str());
}
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_nodex_gameportstudio_TccTestService_runTccSmokeTest(
        JNIEnv* env, jobject, jobject javaAssetManager, jstring filesPath) {
    TCCState* state = nullptr;
    try {
        if (!javaAssetManager || !filesPath)
            return toJava(env, "ERROR: Faltan AssetManager o ruta de almacenamiento.");

        const char* baseChars = env->GetStringUTFChars(filesPath, nullptr);
        if (!baseChars)
            return toJava(env, "ERROR: No se pudo obtener el almacenamiento privado.");
        const fs::path base(baseChars);
        env->ReleaseStringUTFChars(filesPath, baseChars);

        AAssetManager* manager = AAssetManager_fromJava(env, javaAssetManager);
        if (!manager)
            return toJava(env, "ERROR: Android no proporcionó un AssetManager válido.");

        const fs::path runtimeDir = base / "gameport-tcc-smoke";
        const fs::path runtimeLibDir = runtimeDir / "lib";
        fs::create_directories(runtimeLibDir);

        tccLog("Smoke 1/5: configurando AssetManager y runtime ARM64");
        atcc_set_asset_manager(manager);
        atcc_set_libtcc1_src_path("gameport_tcc/libtcc1_src");
        atcc_set_include_path("gameport_tcc/include");
        // libtcc_ext concatenates DEST_PATH + "libtcc1.a" when checking whether
        // the runtime archive already exists. The trailing slash is required.
        std::string runtimeLibDirWithSlash = runtimeLibDir.string();
        if (runtimeLibDirWithSlash.empty() || runtimeLibDirWithSlash.back() != '/')
            runtimeLibDirWithSlash.push_back('/');
        atcc_set_libtcc1_dest_path(runtimeLibDirWithSlash.c_str());
        atcc_set_libtcc1_obj_path(runtimeLibDir.c_str());
        atcc_set_error_func(nullptr, tccError);

        tccLog("Smoke 2/5: preparando libtcc1 para ARM64");
        if (atcc_build_libtcc1() != 0)
            return toJava(env, "ERROR: No se pudo preparar libtcc1 ARM64. Revisa los assets de TinyCC.");

        tccLog("Smoke 3/5: creando estado TinyCC");
        state = atcc_new();
        if (!state)
            return toJava(env, "ERROR: atcc_new no pudo crear el compilador.");

        const char* source =
            "static int add_values(int a, int b) { return a + b; }\n"
            "int gameport_smoke_test(void) { return add_values(19, 23); }\n";
        const fs::path objectPath = runtimeDir / "libgameport-tcc-smoke-test.so";
        std::string failure;

        tccLog("Smoke 4/5: compilando C y enlazando biblioteca compartida ARM64");
        if (tcc_set_output_type(state, TCC_OUTPUT_DLL) < 0)
            failure = "tcc_set_output_type(TCC_OUTPUT_DLL) falló.";
        if (failure.empty() && tcc_compile_string(state, source) < 0)
            failure = "TinyCC no pudo compilar el C de prueba.";
        if (failure.empty() && tcc_output_file(state, objectPath.c_str()) < 0)
            failure = "TinyCC no pudo enlazar la biblioteca compartida de prueba.";

        tcc_delete(state);
        state = nullptr;

        if (!failure.empty()) return toJava(env, "ERROR: " + failure);
        if (!fs::is_regular_file(objectPath) || fs::file_size(objectPath) < 64)
            return toJava(env, "ERROR: TinyCC no generó una biblioteca compartida válida.");

        std::ifstream objectFile(objectPath, std::ios::binary);
        Elf64_Ehdr header{};
        objectFile.read(reinterpret_cast<char*>(&header), sizeof(header));
        if (!objectFile || std::memcmp(header.e_ident, ELFMAG, SELFMAG) != 0 ||
            header.e_ident[EI_CLASS] != ELFCLASS64 ||
            header.e_ident[EI_DATA] != ELFDATA2LSB ||
            header.e_type != ET_DYN || header.e_machine != EM_AARCH64) {
            return toJava(env, "ERROR: El resultado no es una biblioteca ELF64 compartida ARM64.");
        }

        tccLog("Smoke 5/5: biblioteca ELF64 ET_DYN AArch64 verificada");
        return toJava(env,
            "TINYCC ARM64 OK\n"
            "Runtime libtcc1 preparado.\n"
            "C compilado y enlazado a biblioteca ELF64 ET_DYN AArch64.\n"
            "Prueba real de compilación y enlace TinyCC completada; no verifica el runtime SDL2 del juego.");
    } catch (const std::exception& e) {
        if (state) tcc_delete(state);
        return toJava(env, std::string("ERROR nativo en la prueba TinyCC: ") + e.what());
    } catch (...) {
        if (state) tcc_delete(state);
        return toJava(env, "ERROR nativo desconocido durante la prueba TinyCC.");
    }
}
