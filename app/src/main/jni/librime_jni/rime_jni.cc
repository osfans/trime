// SPDX-FileCopyrightText: 2015 - 2024 Rime community
//
// SPDX-License-Identifier: GPL-3.0-or-later

#include <rime_api.h>

#include <cstring>
#include <memory>
#include <stdexcept>
#include <string>
#include <string_view>
#include <tuple>
#include <vector>

#include "frontend.h"
#include "jni-utils.h"
#include "objconv.h"
#include "session.h"

#define MAX_BUFFER_LENGTH 2048

namespace {
constexpr int kMaxCandidateQueryLimit = 256;
}  // namespace

extern void rime_require_module_lua();
extern void rime_require_module_octagram();
extern void rime_require_module_predict();
// librime is compiled as a static library, we have to link modules explicitly
static void declare_librime_module_dependencies() {
  rime_require_module_lua();
  rime_require_module_octagram();
  rime_require_module_predict();
}

class Rime {
 public:
  Rime() : rime(rime_get_api()) {}
  Rime(Rime const&) = delete;
  void operator=(Rime const&) = delete;

  static Rime& Instance() {
    static Rime instance;
    return instance;
  }

  void startup(bool fullCheck,
               const RimeNotificationHandler& notificationHandler) {
    const char* userDir = getenv("RIME_USER_DATA_DIR");
    const char* sharedDir = getenv("RIME_SHARED_DATA_DIR");
    const char* versionName = getenv("RIME_DISTRIBUTION_VERSION");

    RIME_STRUCT(RimeTraits, trime_traits)
    trime_traits.shared_data_dir = sharedDir;
    trime_traits.user_data_dir = userDir;
    trime_traits.log_dir = "";  // set empty log_dir to log to logcat only
    trime_traits.app_name = "rime.trime";
    trime_traits.distribution_name = "Trime";
    trime_traits.distribution_code_name = "trime";
    trime_traits.distribution_version = versionName;

    rime->setup(&trime_traits);
    rime->initialize(&trime_traits);
    rime->set_notification_handler(notificationHandler, GlobalRef->jvm);
    rime->start_maintenance(fullCheck);
  }

  bool deploySchema(std::string_view schemaFile) {
    return rime->deploy_schema(schemaFile.data());
  }

  bool deployConfigFile(std::string_view configFile,
                        std::string_view versionKey) {
    return rime->deploy_config_file(configFile.data(), versionKey.data());
  }

  bool processKey(int keycode, int mask) {
    return rime->process_key(session(), keycode, mask);
  }

  bool simulateKeySequence(const std::string& sequence) {
    return rime->simulate_key_sequence(session(), sequence.data());
  }

  bool commitComposition() { return rime->commit_composition(session()); }

  void clearComposition() { rime->clear_composition(session()); }

  std::unique_ptr<CommitProto> commit() {
    RIME_STRUCT(RimeCommit, data)
    if (rime->get_commit(session(), &data)) {
      auto p = std::make_unique<CommitProto>(&data);
      rime->free_commit(&data);
      return p;
    }
    return std::make_unique<CommitProto>();
  }

  std::unique_ptr<ContextProto> context(bool includeMenu = true) {
    RIME_STRUCT(RimeContext, data)
    auto s = session();
    if (rime->get_context(s, &data)) {
      auto input = rime->get_input(s);
      auto caretPos = rime->get_caret_pos(s);
      auto p =
          std::make_unique<ContextProto>(&data, input, caretPos, includeMenu);
      rime->free_context(&data);
      return p;
    }
    return std::make_unique<ContextProto>();
  }

  std::unique_ptr<StatusProto> status() {
    RIME_STRUCT(RimeStatus, data)
    if (rime->get_status(session(), &data)) {
      auto p = std::make_unique<StatusProto>(&data);
      rime->free_status(&data);
      return p;
    }
    return std::make_unique<StatusProto>();
  }

  void setOption(std::string_view key, bool value) {
    rime->set_option(session(), key.data(), value);
  }

  void setProperty(const std::string& name, const std::string& value) {
    rime->set_property(session(), name.c_str(), value.c_str());
  }

  bool getOption(std::string_view key) {
    return rime->get_option(session(), key.data());
  }

  std::string currentSchemaId() {
    char result[MAX_BUFFER_LENGTH];
    return rime->get_current_schema(session(), result, MAX_BUFFER_LENGTH)
               ? result
               : "";
  }

  std::vector<SchemaItem> schemaList() {
    std::vector<SchemaItem> result;
    RimeSchemaList list{};
    if (rime->get_schema_list(&list)) {
      result = SchemaItem::fromCList(list);
      rime->free_schema_list(&list);
    }
    return result;
  }

  bool selectSchema(std::string_view schemaId) {
    return rime->select_schema(session(), schemaId.data());
  }

  std::string rawInput() {
    auto cStr = rime->get_input(session());
    return cStr ? cStr : "";
  }

  size_t caretPosition() { return rime->get_caret_pos(session()); }

  void setCaretPosition(size_t caretPos) {
    rime->set_caret_pos(session(), caretPos);
  }

  bool selectCandidate(size_t index, bool global) {
    if (global) {
      return rime->select_candidate(session(), index);
    } else {
      return rime->select_candidate_on_current_page(session(), index);
    }
  }

  bool deleteCandidate(size_t index, bool global) {
    if (global) {
      return rime->delete_candidate(session(), index);
    } else {
      return rime->delete_candidate_on_current_page(session(), index);
    }
  }

  bool changePage(bool backward) {
    return rime->change_page(session(), backward);
  }

  std::vector<CandidateProto> getCandidates(int startIndex, int limit) {
    std::vector<CandidateProto> result;
    result.reserve(static_cast<size_t>(limit));
    RimeCandidateListIterator iter{};
    if (rime->candidate_list_from_index(session(), &iter, startIndex)) {
      int count = 0;
      while (rime->candidate_list_next(&iter)) {
        if (count >= limit) break;
        result.emplace_back(iter.candidate);
        ++count;
      }
      rime->candidate_list_end(&iter);
    }
    return result;
  }

  std::tuple<int, int, std::vector<CandidateProto>> getBulkCandidates() {
    constexpr int limit = 16;
    auto list = getCandidates(0, limit);
    // use -1 to indicate it's not sure how many candidates now
    auto size = list.size() < limit ? static_cast<int>(list.size()) : -1;
    auto highlighted = rime_get_highlighted_candidate_index(session());
    return std::make_tuple(size, highlighted, std::move(list));
  }

  void exit() {
    pool_.releaseAll();
    rime->finalize();
  }

  bool sync() {
    pool_.releaseAll();
    return rime->sync_user_data();
  }

  // session pool

  int activateSession(std::string_view app) {
    return pool_.activate(std::string(app));
  }

  size_t sessionCount() const { return pool_.size(); }

  /**
   * Decides whether a librime notification belongs to the currently active
   * session. Messages without a session id (deploy, maintenance) always pass.
   */
  bool shouldForwardNotification(RimeSessionId sessionId) const {
    if (sessionId == 0) return true;
    if (pool_.allowForeignNotifications()) return true;
    return sessionId == pool_.activeId();
  }

 private:
  RimeApi* rime;
  SessionPool pool_;

  RimeSessionId session(bool requestNewSession = true) {
    if (!pool_.hasActive() && requestNewSession) {
      // keep the legacy behaviour of lazily creating the shared session
      pool_.activate("");
    }
    return pool_.activeId();
  }
};

GlobalRefSingleton* GlobalRef = nullptr;

JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM* jvm, void* reserved) {
  JEnv env(jvm);
  if (!env) return JNI_ERR;
  try {
    GlobalRef = new GlobalRefSingleton(jvm, env);
    declare_librime_module_dependencies();
    return JNI_VERSION_1_6;
  } catch (...) {
    if (env->ExceptionCheck()) {
      env->ExceptionDescribe();
      env->ExceptionClear();
    }
    return JNI_ERR;
  }
}

extern "C" JNIEXPORT void JNICALL Java_com_osfans_trime_core_Rime_startupRime(
    JNIEnv* env, jclass clazz, jstring shared_dir, jstring user_dir,
    jstring version_name, jboolean full_check) {
  TRIME_JNI_TRY
  auto notificationHandler = [](void* context_object, RimeSessionId session_id,
                                const char* message_type,
                                const char* message_value) {
    JEnv env(GlobalRef->jvm);
    if (!env) return;
    try {
      if (!message_type || !message_value) return;
      if (!Rime::Instance().shouldForwardNotification(session_id)) return;
      int type = 0;  // unknown
      if (strcmp(message_type, "schema") == 0) {
        type = 1;
      } else if (strcmp(message_type, "option") == 0) {
        type = 2;
      } else if (strcmp(message_type, "deploy") == 0) {
        type = 3;
      }
      JRef<jobjectArray> vararg(
          env, checkJniObject(
                   env, env->NewObjectArray(1, GlobalRef->Object, nullptr),
                   "Failed to allocate notification parameters"));
      JString value(env, message_value);
      env->SetObjectArrayElement(vararg.get(), 0, *value);
      env->CallStaticVoidMethod(GlobalRef->Rime, GlobalRef->HandleRimeMessage,
                                type, vararg.get());
      checkJniException(env, "handleRimeMessage failed");
    } catch (...) {
      if (env->ExceptionCheck()) {
        env->ExceptionDescribe();
        env->ExceptionClear();
      }
    }
  };

  // for rime shared data dir
  setenv("RIME_SHARED_DATA_DIR", CString(env, shared_dir), 1);
  // for rime user data dir
  setenv("RIME_USER_DATA_DIR", CString(env, user_dir), 1);
  setenv("RIME_DISTRIBUTION_VERSION", CString(env, version_name), 1);

  Rime::Instance().startup(full_check, notificationHandler);
  TRIME_JNI_CATCH(env)
}

extern "C" JNIEXPORT void JNICALL
Java_com_osfans_trime_core_Rime_exitRime(JNIEnv* env, jclass /* thiz */) {
  TRIME_JNI_TRY
  Rime::Instance().exit();
  TRIME_JNI_CATCH(env)
}

// deployment
extern "C" JNIEXPORT jboolean JNICALL
Java_com_osfans_trime_core_Rime_deployRimeSchemaFile(JNIEnv* env,
                                                     jclass /* thiz */,
                                                     jstring schema_file) {
  TRIME_JNI_TRY
  std::string schemaFile = CString(env, schema_file);
  requireSafeResourceId(schemaFile, "schema file id");
  return Rime::Instance().deploySchema(schemaFile);
  TRIME_JNI_CATCH_RETURN(env, JNI_FALSE)
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_osfans_trime_core_Rime_deployRimeConfigFile(JNIEnv* env,
                                                     jclass /* thiz */,
                                                     jstring file_name,
                                                     jstring version_key) {
  TRIME_JNI_TRY
  std::string fileName = CString(env, file_name);
  std::string versionKey = CString(env, version_key);
  return Rime::Instance().deployConfigFile(fileName, versionKey);
  TRIME_JNI_CATCH_RETURN(env, JNI_FALSE)
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_osfans_trime_core_Rime_syncRimeUserData(JNIEnv* env,
                                                 jclass /* thiz */) {
  TRIME_JNI_TRY
  return Rime::Instance().sync();
  TRIME_JNI_CATCH_RETURN(env, JNI_FALSE)
}

// session pool
extern "C" JNIEXPORT jint JNICALL
Java_com_osfans_trime_core_Rime_activateRimeSession(JNIEnv* env,
                                                    jclass /* thiz */,
                                                    jstring app) {
  TRIME_JNI_TRY
  // null asks for the session shared by every app
  const std::string appId = app ? std::string(CString(env, app)) : "";
  return Rime::Instance().activateSession(appId);
  TRIME_JNI_CATCH_RETURN(env, -1)
}

extern "C" JNIEXPORT jint JNICALL
Java_com_osfans_trime_core_Rime_rimeSessionCount(JNIEnv* env,
                                                 jclass /* thiz */) {
  TRIME_JNI_TRY
  return static_cast<jint>(Rime::Instance().sessionCount());
  TRIME_JNI_CATCH_RETURN(env, 0)
}

// input
extern "C" JNIEXPORT jboolean JNICALL
Java_com_osfans_trime_core_Rime_processRimeKey(JNIEnv* env, jclass /* thiz */,
                                               jint keycode, jint mask) {
  TRIME_JNI_TRY
  return Rime::Instance().processKey(keycode, mask);
  TRIME_JNI_CATCH_RETURN(env, JNI_FALSE)
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_osfans_trime_core_Rime_commitRimeComposition(JNIEnv* env,
                                                      jclass /* thiz */) {
  TRIME_JNI_TRY
  return Rime::Instance().commitComposition();
  TRIME_JNI_CATCH_RETURN(env, JNI_FALSE)
}

extern "C" JNIEXPORT void JNICALL
Java_com_osfans_trime_core_Rime_clearRimeComposition(JNIEnv* env,
                                                     jclass /* thiz */) {
  TRIME_JNI_TRY
  Rime::Instance().clearComposition();
  TRIME_JNI_CATCH(env)
}

// output
extern "C" JNIEXPORT jobject JNICALL
Java_com_osfans_trime_core_Rime_getRimeCommit(JNIEnv* env, jclass /* thiz */) {
  TRIME_JNI_TRY
  auto commit = Rime::Instance().commit();
  return rimeCommitToJObject(env, *commit);
  TRIME_JNI_CATCH_RETURN(env, nullptr)
}

extern "C" JNIEXPORT jobject JNICALL
Java_com_osfans_trime_core_Rime_getRimeContext(JNIEnv* env, jclass /* thiz */) {
  TRIME_JNI_TRY
  auto context = Rime::Instance().context();
  return rimeContextToJObject(env, *context);
  TRIME_JNI_CATCH_RETURN(env, nullptr)
}

extern "C" JNIEXPORT jobject JNICALL
Java_com_osfans_trime_core_Rime_getRimeStatus(JNIEnv* env, jclass /* thiz */) {
  TRIME_JNI_TRY
  auto status = Rime::Instance().status();
  return rimeStatusToJObject(env, *status);
  TRIME_JNI_CATCH_RETURN(env, nullptr)
}

// runtime options
extern "C" JNIEXPORT void JNICALL Java_com_osfans_trime_core_Rime_setRimeOption(
    JNIEnv* env, jclass /* thiz */, jstring option, jboolean value) {
  TRIME_JNI_TRY
  std::string optionStr = CString(env, option);
  Rime::Instance().setOption(optionStr, value);
  TRIME_JNI_CATCH(env)
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_osfans_trime_core_Rime_getRimeOption(JNIEnv* env, jclass /* thiz */,
                                              jstring option) {
  TRIME_JNI_TRY
  std::string optionStr = CString(env, option);
  return Rime::Instance().getOption(optionStr);
  TRIME_JNI_CATCH_RETURN(env, JNI_FALSE)
}

extern "C" JNIEXPORT void JNICALL
Java_com_osfans_trime_core_Rime_setRimeProperty(JNIEnv* env, jclass /* thiz */,
                                                jstring name, jstring value) {
  TRIME_JNI_TRY
  std::string nameStr = CString(env, name);
  std::string valueStr = CString(env, value);
  Rime::Instance().setProperty(nameStr, valueStr);
  TRIME_JNI_CATCH(env)
}

extern "C" JNIEXPORT jobjectArray JNICALL
Java_com_osfans_trime_core_Rime_getRimeSchemaList(JNIEnv* env,
                                                  jclass /* thiz */) {
  TRIME_JNI_TRY
  return rimeSchemaListToJObjectArray(env, Rime::Instance().schemaList());
  TRIME_JNI_CATCH_RETURN(env, nullptr)
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_osfans_trime_core_Rime_getCurrentRimeSchema(JNIEnv* env,
                                                     jclass /* thiz */) {
  TRIME_JNI_TRY
  return newJavaString(env, Rime::Instance().currentSchemaId());
  TRIME_JNI_CATCH_RETURN(env, nullptr)
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_osfans_trime_core_Rime_selectRimeSchema(JNIEnv* env, jclass /* thiz */,
                                                 jstring schema_id) {
  TRIME_JNI_TRY
  std::string schemaId = CString(env, schema_id);
  requireSafeResourceId(schemaId, "schema id");
  return Rime::Instance().selectSchema(schemaId);
  TRIME_JNI_CATCH_RETURN(env, JNI_FALSE)
}

// testing
extern "C" JNIEXPORT jboolean JNICALL
Java_com_osfans_trime_core_Rime_simulateRimeKeySequence(JNIEnv* env,
                                                        jclass /* thiz */,
                                                        jstring key_sequence) {
  TRIME_JNI_TRY
  return Rime::Instance().simulateKeySequence(CString(env, key_sequence));
  TRIME_JNI_CATCH_RETURN(env, JNI_FALSE)
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_osfans_trime_core_Rime_getRimeRawInput(JNIEnv* env,
                                                jclass /* thiz */) {
  TRIME_JNI_TRY
  return newJavaString(env, Rime::Instance().rawInput());
  TRIME_JNI_CATCH_RETURN(env, nullptr)
}

extern "C" JNIEXPORT jint JNICALL
Java_com_osfans_trime_core_Rime_getRimeCaretPos(JNIEnv* env,
                                                jclass /* thiz */) {
  TRIME_JNI_TRY
  return static_cast<jint>(Rime::Instance().caretPosition());
  TRIME_JNI_CATCH_RETURN(env, 0)
}

extern "C" JNIEXPORT void JNICALL
Java_com_osfans_trime_core_Rime_setRimeCaretPos(JNIEnv* env, jclass /* thiz */,
                                                jint caret_pos) {
  TRIME_JNI_TRY
  Rime::Instance().setCaretPosition(static_cast<size_t>(caret_pos));
  TRIME_JNI_CATCH(env)
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_osfans_trime_core_Rime_selectRimeCandidate(JNIEnv* env,
                                                    jclass /* thiz */,
                                                    jint index,
                                                    jboolean global) {
  TRIME_JNI_TRY
  return Rime::Instance().selectCandidate(static_cast<size_t>(index), global);
  TRIME_JNI_CATCH_RETURN(env, JNI_FALSE)
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_osfans_trime_core_Rime_deleteRimeCandidate(JNIEnv* env,
                                                    jclass /* thiz */,
                                                    jint index,
                                                    jboolean global) {
  TRIME_JNI_TRY
  return Rime::Instance().deleteCandidate(static_cast<size_t>(index), global);
  TRIME_JNI_CATCH_RETURN(env, JNI_FALSE)
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_osfans_trime_core_Rime_changeRimeCandidatePage(JNIEnv* env,
                                                        jclass clazz,
                                                        jboolean backward) {
  TRIME_JNI_TRY
  return Rime::Instance().changePage(backward);
  TRIME_JNI_CATCH_RETURN(env, JNI_FALSE)
}

extern "C" JNIEXPORT jobjectArray JNICALL
Java_com_osfans_trime_core_Rime_getRimeCandidates(JNIEnv* env, jclass clazz,
                                                  jint start_index,
                                                  jint limit) {
  TRIME_JNI_TRY
  if (start_index < 0 || limit <= 0 || limit > kMaxCandidateQueryLimit) {
    throw std::invalid_argument("Candidate range out of bounds");
  }
  return rimeCandidateListToJObjectArray(
      env, Rime::Instance().getCandidates(start_index, limit));
  TRIME_JNI_CATCH_RETURN(env, nullptr)
}

extern "C" JNIEXPORT jobject JNICALL
Java_com_osfans_trime_core_Rime_getRimeResponse(JNIEnv* env, jclass clazz,
                                                jboolean paging_mode) {
  TRIME_JNI_TRY
  auto commit = Rime::Instance().commit();
  // the menu is only needed in paging mode, otherwise its candidates would be
  // duplicated by the bulk candidates query below
  auto context = Rime::Instance().context(paging_mode);
  auto status = Rime::Instance().status();
  auto jCommit = JRef(env, rimeCommitToJObject(env, *commit));
  auto jComposition =
      JRef(env, rimeCompositionToJObject(env, context->composition));
  auto jStatus = JRef(env, rimeStatusToJObject(env, *status));
  // keep the local references alive until RimeResponse is constructed below
  jobject jCandidates = nullptr;
  if (paging_mode) {
    // the candidate layout is queried right where the page is built, so the
    // consumer does not need a separate rime option round-trip per key
    auto& rime = Rime::Instance();
    bool is_horizontal_layout =
        rime.getOption("_linear") || rime.getOption("_horizontal");
    jCandidates =
        rimeCandidatesPagedToJObject(env, context->menu, is_horizontal_layout);
  } else {
    auto [size, highlighted, list] = Rime::Instance().getBulkCandidates();
    auto jList =
        JRef<jobjectArray>(env, rimeCandidateListToJObjectArray(env, list));
    jCandidates = checkJniObject(
        env,
        env->NewObject(GlobalRef->CandidatesBulk, GlobalRef->CandidatesBulkInit,
                       size, highlighted, *jList),
        "Failed to construct Candidates.Bulk");
  }
  JRef<jobject> candidatesRef(env, jCandidates);
  return rimeResponseToJObject(env, *jCommit, *jComposition,
                               candidatesRef.get(), *jStatus);
  TRIME_JNI_CATCH_RETURN(env, nullptr)
}
