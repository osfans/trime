// SPDX-FileCopyrightText: 2015 - 2024 Rime community
//
// SPDX-License-Identifier: GPL-3.0-or-later

#include <rime_levers_api.h>

#include <string>
#include <string_view>
#include <vector>

#include "jni-utils.h"
#include "objconv.h"

static RimeLeversApi* rime_get_levers_api() {
  return reinterpret_cast<RimeLeversApi*>(
      rime_get_api()->find_module("levers")->get_api());
}

class SwitcherSettings {
 public:
  SwitcherSettings()
      : levers(rime_get_levers_api()),
        switcher(levers->switcher_settings_init()) {
    levers->load_settings(reinterpret_cast<RimeCustomSettings*>(switcher));
  }
  ~SwitcherSettings() {
    levers->custom_settings_destroy(
        reinterpret_cast<RimeCustomSettings*>(switcher));
  }

  SwitcherSettings(const SwitcherSettings&) = delete;
  SwitcherSettings& operator=(const SwitcherSettings&) = delete;

  std::vector<SchemaItem> availableSchemas() {
    std::vector<SchemaItem> result;
    RimeSchemaList list{};
    if (levers->get_available_schema_list(switcher, &list)) {
      result = SchemaItem::fromCList(list);
      levers->schema_list_destroy(&list);
    }
    return result;
  }

  std::vector<SchemaItem> selectedSchemas() {
    std::vector<SchemaItem> result;
    RimeSchemaList list{};
    if (levers->get_selected_schema_list(switcher, &list)) {
      result = SchemaItem::fromCList(list);
      levers->schema_list_destroy(&list);
    }
    return result;
  }

  bool selectSchemas(const std::vector<std::string>& schemas) {
    const auto length = schemas.size();
    std::vector<const char*> input;
    input.reserve(length);
    for (const auto& id : schemas) {
      input.push_back(id.c_str());
    }
    bool result =
        levers->select_schemas(switcher, input.empty() ? nullptr : input.data(),
                               static_cast<int>(length));
    if (result) {
      levers->save_settings(reinterpret_cast<RimeCustomSettings*>(switcher));
    }
    return result;
  }

  std::vector<std::string> userDictList() {
    std::vector<std::string> result;
    RimeUserDictIterator iter{};
    if (levers->user_dict_iterator_init(&iter)) {
      while (true) {
        auto name = levers->next_user_dict(&iter);
        if (!name) break;
        result.emplace_back(name);
      }
      levers->user_dict_iterator_destroy(&iter);
    }
    return result;
  }

  bool backupUserDict(std::string_view dictName) {
    return levers->backup_user_dict(dictName.data());
  }

  bool restoreUserDict(std::string_view snapshotFile) {
    return levers->restore_user_dict(snapshotFile.data());
  }

  int exportUserDict(std::string_view dictName, std::string_view textFile) {
    return levers->export_user_dict(dictName.data(), textFile.data());
  }

  int importUserDict(std::string_view dictName, std::string_view textFile) {
    return levers->import_user_dict(dictName.data(), textFile.data());
  }

 private:
  RimeLeversApi* levers;
  RimeSwitcherSettings* switcher;
};

extern "C" JNIEXPORT jobjectArray JNICALL
Java_com_osfans_trime_core_Rime_getAvailableRimeSchemaList(JNIEnv* env,
                                                           jclass /* thiz */) {
  TRIME_JNI_TRY
  SwitcherSettings switcher;
  return rimeSchemaListToJObjectArray(env, switcher.availableSchemas());
  TRIME_JNI_CATCH_RETURN(env, nullptr)
}

extern "C" JNIEXPORT jobjectArray JNICALL
Java_com_osfans_trime_core_Rime_getSelectedRimeSchemaList(JNIEnv* env,
                                                          jclass /* thiz */) {
  TRIME_JNI_TRY
  SwitcherSettings switcher;
  return rimeSchemaListToJObjectArray(env, switcher.selectedSchemas());
  TRIME_JNI_CATCH_RETURN(env, nullptr)
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_osfans_trime_core_Rime_selectRimeSchemas(JNIEnv* env,
                                                  jclass /* thiz */,
                                                  jobjectArray array) {
  TRIME_JNI_TRY
  SwitcherSettings switcher;
  return switcher.selectSchemas(stringArrayToStringVector(env, array));
  TRIME_JNI_CATCH_RETURN(env, JNI_FALSE)
}

extern "C" JNIEXPORT jobjectArray JNICALL
Java_com_osfans_trime_data_userdict_UserDictManager_getUserDictListNative(
    JNIEnv* env, jclass clazz) {
  TRIME_JNI_TRY
  SwitcherSettings switcher;
  return stringVectorToJStringArray(env, switcher.userDictList());
  TRIME_JNI_CATCH_RETURN(env, nullptr)
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_osfans_trime_data_userdict_UserDictManager_backupUserDictNative(
    JNIEnv* env, jclass clazz, jstring dict_name) {
  TRIME_JNI_TRY
  SwitcherSettings switcher;
  std::string dictName = CString(env, dict_name);
  return switcher.backupUserDict(dictName);
  TRIME_JNI_CATCH_RETURN(env, JNI_FALSE)
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_osfans_trime_data_userdict_UserDictManager_restoreUserDictNative(
    JNIEnv* env, jclass clazz, jstring snapshot_file) {
  TRIME_JNI_TRY
  SwitcherSettings switcher;
  std::string snapshotFile = CString(env, snapshot_file);
  return switcher.restoreUserDict(snapshotFile);
  TRIME_JNI_CATCH_RETURN(env, JNI_FALSE)
}

extern "C" JNIEXPORT jint JNICALL
Java_com_osfans_trime_data_userdict_UserDictManager_exportUserDictNative(
    JNIEnv* env, jclass clazz, jstring dict_name, jstring text_file) {
  TRIME_JNI_TRY
  SwitcherSettings switcher;
  std::string dictName = CString(env, dict_name);
  std::string textFile = CString(env, text_file);
  return switcher.exportUserDict(dictName, textFile);
  TRIME_JNI_CATCH_RETURN(env, -1)
}

extern "C" JNIEXPORT jint JNICALL
Java_com_osfans_trime_data_userdict_UserDictManager_importUserDictNative(
    JNIEnv* env, jclass clazz, jstring dict_name, jstring text_file) {
  TRIME_JNI_TRY
  SwitcherSettings switcher;
  std::string dictName = CString(env, dict_name);
  std::string textFile = CString(env, text_file);
  return switcher.importUserDict(dictName, textFile);
  TRIME_JNI_CATCH_RETURN(env, -1)
}
