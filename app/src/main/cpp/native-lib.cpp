#include <jni.h>
#include <android/asset_manager_jni.h>
#include <android/log.h>
#include <tcc/libtcc_ext.h>

#include <string>
#include <mutex>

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
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_nodex_gameportstudio_MainActivity_runTccSmokeTest(
        JNIEnv* env, jobject, jobject assetManager, jstring filesPath) {
    clearErrors();
    AAssetManager* manager = AAssetManager_fromJava(env, assetManager);
    if (!manager) return toJava(env, "ERROR: Android no pudo abrir los recursos del compilador.");

    const char* base = env->GetStringUTFChars(filesPath, nullptr);
    if (!base) return toJava(env, "ERROR: No se pudo obtener el almacenamiento privado.");
    const std::string runtimeDir = std::string(base) + "/gameport-tcc";
    const std::string runtimeLibDir = runtimeDir + "/lib";
    env->ReleaseStringUTFChars(filesPath, base);

    atcc_set_asset_manager(manager);
    atcc_set_libtcc1_src_path("gameport_tcc/libtcc1_src");
    atcc_set_include_path("gameport_tcc/include");
    atcc_set_libtcc1_dest_path(runtimeLibDir.c_str());
    atcc_set_libtcc1_obj_path(runtimeLibDir.c_str());
    atcc_set_error_func(nullptr, tccError);

    if (atcc_build_libtcc1() != 0) {
        return toJava(env, "ERROR: No se pudo preparar libtcc1. " + errors());
    }
    TCCState* state = atcc_new();
    if (!state) return toJava(env, "ERROR: No se pudo iniciar TinyCC. " + errors());

    const char* source =
        "static int add_values(int a, int b) { return a + b; }\n"
        "int gameport_smoke_test(void) { return add_values(19, 23); }\n";
    std::string failure;
    if (tcc_set_output_type(state, TCC_OUTPUT_MEMORY) < 0) {
        failure = "tcc_set_output_type falló.";
    } else if (tcc_compile_string(state, source) < 0) {
        failure = "TinyCC no pudo compilar el programa C de prueba.";
    } else if (tcc_relocate(state, TCC_RELOCATE_AUTO) < 0) {
        failure = "TinyCC no pudo reubicar el código generado en memoria.";
    } else {
        using SmokeFunction = int (*)();
        auto function = reinterpret_cast<SmokeFunction>(tcc_get_symbol(state, "gameport_smoke_test"));
        if (!function) failure = "No se encontró la función compilada.";
        else {
            const int value = function();
            tcc_delete(state);
            if (value == 42) return toJava(env,
                "COMPILADOR LOCAL OPERATIVO\nTinyCC ARM64 compiló y ejecutó C en memoria.\nPrueba: 19 + 23 = 42.\n");
            return toJava(env, "ERROR: Resultado inesperado: " + std::to_string(value));
        }
    }
    tcc_delete(state);
    const std::string detail = errors();
    return toJava(env, "ERROR: " + failure + (detail.empty() ? "" : "\n" + detail));
}
