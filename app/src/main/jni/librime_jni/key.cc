// SPDX-FileCopyrightText: 2015 - 2024 Rime community
//
// SPDX-License-Identifier: GPL-3.0-or-later

#include <rime/key_event.h>
#include <rime/key_table.h>

#include <string>

#include "jni-utils.h"

extern "C" JNIEXPORT jobject JNICALL
Java_com_osfans_trime_core_RimeKeyEvent_parse(JNIEnv* env, jclass clazz,
                                              jstring repr) {
  TRIME_JNI_TRY
  std::string reprStr = CString(env, repr);
  rime::KeyEvent ke;
  ke.Parse(reprStr);
  JString jRepr(env, ke.repr());
  jobject result = env->NewObject(GlobalRef->KeyEvent, GlobalRef->KeyEventInit,
                                  ke.keycode(), ke.modifier(), *jRepr);
  return checkJniObject(env, result, "Failed to construct RimeKeyEvent");
  TRIME_JNI_CATCH_RETURN(env, nullptr)
}

extern "C" JNIEXPORT jint JNICALL
Java_com_osfans_trime_core_RimeKeyEvent_getModifierByName(JNIEnv* env,
                                                          jclass /* thiz */,
                                                          jstring name) {
  TRIME_JNI_TRY
  std::string nameStr = CString(env, name);
  return RimeGetModifierByName(nameStr.c_str());
  TRIME_JNI_CATCH_RETURN(env, 0)
}

extern "C" JNIEXPORT jint JNICALL
Java_com_osfans_trime_core_RimeKeyEvent_getKeycodeByName(JNIEnv* env,
                                                         jclass /* thiz */,
                                                         jstring name) {
  TRIME_JNI_TRY
  std::string nameStr = CString(env, name);
  return RimeGetKeycodeByName(nameStr.c_str());
  TRIME_JNI_CATCH_RETURN(env, 0)
}
