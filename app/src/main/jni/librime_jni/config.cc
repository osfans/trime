#include <rime/config.h>
#include <rime_api.h>

#include <string>
#include <vector>

#include "jni-utils.h"
#include "objconv.h"

namespace {

enum class ConfigKind {
  kConfig,
  kUserConfig,
  kSchema,
};

jlong openConfig(JNIEnv* env, jstring config_id, ConfigKind kind) {
  std::string configId = CString(env, config_id);
  requireSafeResourceId(configId, "config id");

  auto* config = new RimeConfig{};
  Bool opened = False;
  switch (kind) {
    case ConfigKind::kConfig:
      opened = rime_get_api()->config_open(configId.c_str(), config);
      break;
    case ConfigKind::kUserConfig:
      opened = rime_get_api()->user_config_open(configId.c_str(), config);
      break;
    case ConfigKind::kSchema:
      opened = rime_get_api()->schema_open(configId.c_str(), config);
      break;
  }
  if (!opened) {
    delete config;
    return 0;
  }
  return reinterpret_cast<jlong>(config);
}

}  // namespace

extern "C" JNIEXPORT jlong JNICALL
Java_com_osfans_trime_core_RimeConfig_openRimeConfig(JNIEnv* env,
                                                     jclass /* thiz */,
                                                     jstring config_id) {
  TRIME_JNI_TRY
  return openConfig(env, config_id, ConfigKind::kConfig);
  TRIME_JNI_CATCH_RETURN(env, 0)
}

extern "C" JNIEXPORT jlong JNICALL
Java_com_osfans_trime_core_RimeConfig_openRimeUserConfig(JNIEnv* env,
                                                         jclass /* thiz */,
                                                         jstring config_id) {
  TRIME_JNI_TRY
  return openConfig(env, config_id, ConfigKind::kUserConfig);
  TRIME_JNI_CATCH_RETURN(env, 0)
}

extern "C" JNIEXPORT jlong JNICALL
Java_com_osfans_trime_core_RimeConfig_openRimeSchema(JNIEnv* env,
                                                     jclass /* thiz */,
                                                     jstring schema_id) {
  TRIME_JNI_TRY
  return openConfig(env, schema_id, ConfigKind::kSchema);
  TRIME_JNI_CATCH_RETURN(env, 0)
}

extern "C" JNIEXPORT void JNICALL
Java_com_osfans_trime_core_RimeConfig_closeRimeConfig(JNIEnv* env,
                                                      jclass /* thiz */,
                                                      jlong peer) {
  TRIME_JNI_TRY
  auto* config = reinterpret_cast<RimeConfig*>(peer);
  if (config->ptr) {
    reinterpret_cast<rime::Config*>(config->ptr)->Save();
  }
  rime_get_api()->config_close(config);
  delete config;
  TRIME_JNI_CATCH(env)
}

extern "C" JNIEXPORT jobject JNICALL
Java_com_osfans_trime_core_RimeConfig_getRimeConfigInt(JNIEnv* env,
                                                       jclass /* thiz */,
                                                       jlong peer,
                                                       jstring key) {
  TRIME_JNI_TRY
  std::string keyStr = CString(env, key);
  int value = 0;
  if (!rime_get_api()->config_get_int(reinterpret_cast<RimeConfig*>(peer),
                                      keyStr.c_str(), &value)) {
    return nullptr;
  }
  return checkJniObject(
      env, env->NewObject(GlobalRef->Integer, GlobalRef->IntegerInit, value),
      "Failed to construct Integer");
  TRIME_JNI_CATCH_RETURN(env, nullptr)
}

extern "C" JNIEXPORT jobject JNICALL
Java_com_osfans_trime_core_RimeConfig_getRimeConfigBool(JNIEnv* env,
                                                        jclass /* thiz */,
                                                        jlong peer,
                                                        jstring key) {
  TRIME_JNI_TRY
  std::string keyStr = CString(env, key);
  Bool value = False;
  if (!rime_get_api()->config_get_bool(reinterpret_cast<RimeConfig*>(peer),
                                       keyStr.c_str(), &value)) {
    return nullptr;
  }
  return checkJniObject(
      env,
      env->NewObject(GlobalRef->Boolean, GlobalRef->BooleanInit,
                     value != False ? JNI_TRUE : JNI_FALSE),
      "Failed to construct Boolean");
  TRIME_JNI_CATCH_RETURN(env, nullptr)
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_osfans_trime_core_RimeConfig_getRimeConfigString(JNIEnv* env,
                                                          jclass /* thiz */,
                                                          jlong peer,
                                                          jstring key) {
  TRIME_JNI_TRY
  std::string keyStr = CString(env, key);
  const char* value = rime_get_api()->config_get_cstring(
      reinterpret_cast<RimeConfig*>(peer), keyStr.c_str());
  if (!value) return nullptr;
  return newJavaString(env, value);
  TRIME_JNI_CATCH_RETURN(env, nullptr)
}

extern "C" JNIEXPORT jobjectArray JNICALL
Java_com_osfans_trime_core_RimeConfig_getRimeConfigListItemPath(
    JNIEnv* env, jclass /* thiz */, jlong peer, jstring key) {
  TRIME_JNI_TRY
  auto* config = reinterpret_cast<RimeConfig*>(peer);
  std::string keyStr = CString(env, key);
  std::vector<std::string> paths;
  RimeConfigIterator iter{};
  if (rime_get_api()->config_begin_list(&iter, config, keyStr.c_str())) {
    while (rime_get_api()->config_next(&iter)) {
      if (iter.path) paths.emplace_back(iter.path);
    }
    rime_get_api()->config_end(&iter);
  }
  return stringVectorToJStringArray(env, paths);
  TRIME_JNI_CATCH_RETURN(env, nullptr)
}

extern "C" JNIEXPORT jobjectArray JNICALL
Java_com_osfans_trime_core_RimeConfig_getRimeConfigMapItemPath(
    JNIEnv* env, jclass /* thiz */, jlong peer, jstring key) {
  TRIME_JNI_TRY
  auto* config = reinterpret_cast<RimeConfig*>(peer);
  std::string keyStr = CString(env, key);
  std::vector<std::string> paths;
  RimeConfigIterator iter{};
  if (rime_get_api()->config_begin_map(&iter, config, keyStr.c_str())) {
    while (rime_get_api()->config_next(&iter)) {
      if (iter.path) paths.emplace_back(iter.path);
    }
    rime_get_api()->config_end(&iter);
  }
  return stringVectorToJStringArray(env, paths);
  TRIME_JNI_CATCH_RETURN(env, nullptr)
}

extern "C" JNIEXPORT void JNICALL
Java_com_osfans_trime_core_RimeConfig_setRimeConfigBool(JNIEnv* env,
                                                        jclass /* thiz */,
                                                        jlong peer, jstring key,
                                                        jboolean value) {
  TRIME_JNI_TRY
  std::string keyStr = CString(env, key);
  rime_get_api()->config_set_bool(reinterpret_cast<RimeConfig*>(peer),
                                  keyStr.c_str(), value);
  TRIME_JNI_CATCH(env)
}
