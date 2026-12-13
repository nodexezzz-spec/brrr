#include <jni.h>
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
        JNIEnv* env, jobject, jobject, jstring filesPath) {
    TCCState* state = nullptr;
    try {
        const char* base = env->GetStringUTFChars(filesPath, nullptr);
        if (!base) return toJava(env, "ERROR: No se pudo obtener el almacenamiento privado.");
        const fs::path runtimeDir = fs::path(base) / "gameport-tcc-smoke";
        env->ReleaseStringUTFChars(filesPath, base);
        fs::create_directories(runtimeDir);

        tccLog("Smoke 1/4: creando estado TinyCC (biblioteca independiente)");
        state = tcc_new();
        if (!state) return toJava(env, "ERROR: tcc_new no pudo crear el compilador.");
        tcc_set_error_func(state, nullptr, tccError);

        const char* source =
            "static int add_values(int a, int b) { return a + b; }\\n"
            "int gameport_smoke_test(void) { return add_values(19, 23); }\\n";
        const fs::path objectPath = runtimeDir / "smoke-test.o";
        std::string failure;

        tccLog("Smoke 2/4: seleccionando salida OBJ");
        if (tcc_set_output_type(state, TCC_OUTPUT_OBJ) < 0)
            failure = "tcc_set_output_type(TCC_OUTPUT_OBJ) falló.";
        if (failure.empty()) {
            tccLog("Smoke 3/4: compilando C de prueba");
            if (tcc_compile_string(state, source) < 0)
                failure = "TinyCC no pudo compilar el C de prueba.";
        }
        if (failure.empty()) {
            tccLog("Smoke 4/4: escribiendo objeto ELF");
            if (tcc_output_file(state, objectPath.c_str()) < 0)
                failure = "TinyCC no pudo escribir el objeto de prueba.";
        }
        tcc_delete(state);
        state = nullptr;

        if (!failure.empty()) return toJava(env, "ERROR: " + failure);
        if (!fs::is_regular_file(objectPath) || fs::file_size(objectPath) < 64)
            return toJava(env, "ERROR: TinyCC no generó un objeto válido.");

        std::ifstream objectFile(objectPath, std::ios::binary);
        unsigned char ident[EI_NIDENT]{};
        objectFile.read(reinterpret_cast<char*>(ident), EI_NIDENT);
        if (!objectFile || std::memcmp(ident, ELFMAG, SELFMAG) != 0 ||
            ident[EI_CLASS] != ELFCLASS64 || ident[EI_DATA] != ELFDATA2LSB)
            return toJava(env, "ERROR: TinyCC generó un objeto que no tiene cabecera ELF64 little-endian.");

        tccLog("Smoke test: compilación OBJ correcta");
        return toJava(env,
            "TINYCC CORE ARM64 OK\\n"
            "C compilado a objeto ELF64.\\n"
            "Esta prueba verifica el compilador core, no el enlace del runtime del juego.");
    } catch (const std::exception& e) {
        if (state) tcc_delete(state);
        return toJava(env, std::string("ERROR nativo en la prueba TinyCC: ") + e.what());
    } catch (...) {
        if (state) tcc_delete(state);
        return toJava(env, "ERROR nativo desconocido durante la prueba TinyCC.");
    }
}
