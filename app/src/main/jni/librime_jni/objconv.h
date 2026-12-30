/*
 * SPDX-FileCopyrightText: 2015 - 2025 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
#pragma once

#include <rime_api.h>

#include <stdexcept>
#include <string>

#include "helper-types.h"
#include "jni-utils.h"

inline jobject rimeSchemaListItemToJObject(JNIEnv* env,
                                           const SchemaItem& item) {
  JString schemaId(env, item.schemaId);
  JString name(env, item.name);
  jobject result =
      env->NewObject(GlobalRef->SchemaListItem, GlobalRef->SchemaListItemInit,
                     *schemaId, *name);
  return checkJniObject(env, result, "Failed to construct SchemaItem");
}

inline jobjectArray rimeSchemaListToJObjectArray(
    JNIEnv* env, const std::vector<SchemaItem>& list) {
  jobjectArray array =
      checkJniObject(env,
                     env->NewObjectArray(static_cast<jsize>(list.size()),
                                         GlobalRef->SchemaListItem, nullptr),
                     "Failed to allocate schema array");
  jsize i = 0;
  for (const auto& item : list) {
    JRef<jobject> jItem(env, rimeSchemaListItemToJObject(env, item));
    env->SetObjectArrayElement(array, i++, jItem.get());
  }
  return array;
}

inline std::vector<std::string> stringArrayToStringVector(JNIEnv* env,
                                                          jobjectArray array) {
  if (!array) {
    throw std::invalid_argument("String array must not be null");
  }
  const jsize length = env->GetArrayLength(array);
  std::vector<std::string> result;
  result.reserve(static_cast<size_t>(length));
  for (jsize i = 0; i < length; ++i) {
    JRef<jstring> jString(
        env, static_cast<jstring>(env->GetObjectArrayElement(array, i)));
    CString cstr(env, *jString);
    result.emplace_back(cstr);
  }
  return result;
}

inline jobjectArray stringVectorToJStringArray(
    JNIEnv* env, const std::vector<std::string>& strings) {
  jobjectArray array =
      checkJniObject(env,
                     env->NewObjectArray(static_cast<jsize>(strings.size()),
                                         GlobalRef->String, nullptr),
                     "Failed to allocate string array");
  jsize i = 0;
  for (const auto& s : strings) {
    JString jString(env, s);
    env->SetObjectArrayElement(array, i++, *jString);
  }
  return array;
}

inline jobject rimeCommitToJObject(JNIEnv* env, const CommitProto& commit) {
  JRef<jstring> text(env,
                     commit.text ? newJavaString(env, *commit.text) : nullptr);
  jobject result =
      env->NewObject(GlobalRef->CommitProto, GlobalRef->CommitProtoInit, *text);
  return checkJniObject(env, result, "Failed to construct CommitProto");
}

inline jobject rimeCandidateToJObject(JNIEnv* env,
                                      const CandidateProto& candidate) {
  JString text(env, candidate.text);
  JString comment(env, candidate.comment);
  JString label(env, candidate.label);
  jobject result =
      env->NewObject(GlobalRef->CandidateProto, GlobalRef->CandidateProtoInit,
                     *text, *comment, *label);
  return checkJniObject(env, result, "Failed to construct CandidateProto");
}

inline jobjectArray rimeCandidateListToJObjectArray(
    JNIEnv* env, const std::vector<CandidateProto>& list) {
  jobjectArray array =
      checkJniObject(env,
                     env->NewObjectArray(static_cast<jsize>(list.size()),
                                         GlobalRef->CandidateProto, nullptr),
                     "Failed to allocate candidate array");
  jsize i = 0;
  for (const auto& candidate : list) {
    JRef<jobject> obj(env, rimeCandidateToJObject(env, candidate));
    env->SetObjectArrayElement(array, i++, obj.get());
  }
  return array;
}

inline jobject rimeCompositionToJObject(JNIEnv* env,
                                        const CompositionProto& composition) {
  JRef<jstring> preedit(env, composition.preedit
                                 ? newJavaString(env, *composition.preedit)
                                 : nullptr);
  JRef<jstring> commitTextPreview(
      env, composition.commitTextPreview
               ? newJavaString(env, *composition.commitTextPreview)
               : nullptr);
  jobject result = env->NewObject(
      GlobalRef->CompositionProto, GlobalRef->CompositionProtoInit,
      composition.length, composition.cursorPos, composition.selStart,
      composition.selEnd, *preedit, *commitTextPreview);
  return checkJniObject(env, result, "Failed to construct CompositionProto");
}

inline jobject rimeCandidatesPagedToJObject(JNIEnv* env, const MenuProto& menu,
                                            bool is_horizontal_layout) {
  const jsize numCandidates = static_cast<jsize>(menu.candidates.size());
  jobjectArray jCandidates = checkJniObject(
      env,
      env->NewObjectArray(numCandidates, GlobalRef->CandidateProto, nullptr),
      "Failed to allocate paged candidate array");
  for (jsize i = 0; i < numCandidates; ++i) {
    JRef<jobject> jCandidate(env,
                             rimeCandidateToJObject(env, menu.candidates[i]));
    env->SetObjectArrayElement(jCandidates, i, jCandidate.get());
  }
  JRef<jobjectArray> candidatesRef(env, jCandidates);
  jobject result = env->NewObject(
      GlobalRef->CandidatesPaged, GlobalRef->CandidatesPagedInit,
      menu.pageNumber != 0, !menu.isLastPage, is_horizontal_layout,
      menu.highlightedCandidateIndex, *candidatesRef);
  return checkJniObject(env, result, "Failed to construct Candidates.Paged");
}

inline jobject rimeContextToJObject(JNIEnv* env, const ContextProto& context) {
  JRef<jobject> composition(env,
                            rimeCompositionToJObject(env, context.composition));
  JString input(env, context.input);
  jobject result =
      env->NewObject(GlobalRef->ContextProto, GlobalRef->ContextProtoInit,
                     composition.get(), *input, context.caretPos);
  return checkJniObject(env, result, "Failed to construct ContextProto");
}

inline jobject rimeStatusToJObject(JNIEnv* env, const StatusProto& status) {
  JString schemaId(env, status.schemaId);
  JString schemaName(env, status.schemaName);
  jobject result = env->NewObject(
      GlobalRef->StatusProto, GlobalRef->StatusProtoInit, *schemaId,
      *schemaName, status.isDisabled, status.isComposing, status.isAsciiMode,
      status.isFullShape, status.isSimplified, status.isTraditional,
      status.isAsciiPunct);
  return checkJniObject(env, result, "Failed to construct StatusProto");
}

inline jobject rimeResponseToJObject(JNIEnv* env, jobject commit,
                                     jobject composition, jobject candidates,
                                     jobject status) {
  jobject result =
      env->NewObject(GlobalRef->RimeResponse, GlobalRef->RimeResponseInit,
                     commit, composition, candidates, status);
  return checkJniObject(env, result, "Failed to construct RimeResponse");
}
