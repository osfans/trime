/*
 * SPDX-FileCopyrightText: 2015 - 2025 Rime community
 *
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
#pragma once

#include <jni.h>
#include <utf8/cpp17.h>

#include <cassert>
#include <cstdint>
#include <exception>
#include <iterator>
#include <limits>
#include <new>
#include <stdexcept>
#include <string>
#include <string_view>

static_assert(sizeof(jchar) == sizeof(char16_t),
              "jchar must be a 16-bit UTF-16 code unit");

static inline void throwJavaException(JNIEnv* env, const char* className,
                                      const char* msg) {
  if (env->ExceptionCheck()) return;

  jclass c = env->FindClass(className);
  if (!c || env->ExceptionCheck()) {
    if (c) env->DeleteLocalRef(c);
    return;
  }
  env->ThrowNew(c, msg ? msg : "");
  env->DeleteLocalRef(c);
}

#define TRIME_JNI_TRY try {
#define TRIME_JNI_CATCH(env)                                                 \
  }                                                                          \
  catch (const std::bad_alloc& e) {                                          \
    throwJavaException(env, "java/lang/OutOfMemoryError", e.what());         \
  }                                                                          \
  catch (const std::invalid_argument& e) {                                   \
    throwJavaException(env, "java/lang/IllegalArgumentException", e.what()); \
  }                                                                          \
  catch (const std::exception& e) {                                          \
    throwJavaException(env, "java/lang/RuntimeException", e.what());         \
  }                                                                          \
  catch (...) {                                                              \
    throwJavaException(env, "java/lang/RuntimeException",                    \
                       "Unknown native exception");                          \
  }

#define TRIME_JNI_CATCH_RETURN(env, fallback)                                \
  }                                                                          \
  catch (const std::bad_alloc& e) {                                          \
    throwJavaException(env, "java/lang/OutOfMemoryError", e.what());         \
    return fallback;                                                         \
  }                                                                          \
  catch (const std::invalid_argument& e) {                                   \
    throwJavaException(env, "java/lang/IllegalArgumentException", e.what()); \
    return fallback;                                                         \
  }                                                                          \
  catch (const std::exception& e) {                                          \
    throwJavaException(env, "java/lang/RuntimeException", e.what());         \
    return fallback;                                                         \
  }                                                                          \
  catch (...) {                                                              \
    throwJavaException(env, "java/lang/RuntimeException",                    \
                       "Unknown native exception");                          \
    return fallback;                                                         \
  }

static inline void checkJniException(JNIEnv* env, const char* what) {
  if (env->ExceptionCheck()) {
    throw std::runtime_error(what ? what : "JNI call failed");
  }
}

static inline bool isSafeResourceId(std::string_view id) {
  if (id.empty() || id == "." || id == "..") return false;
  for (const unsigned char c : id) {
    if (c == '/' || c == '\\' || c == 0 || c < 0x20 || c == 0x7F) return false;
  }
  return true;
}

static inline void requireSafeResourceId(std::string_view id,
                                         const char* what) {
  if (!isSafeResourceId(id)) {
    throw std::invalid_argument(std::string("Invalid ") + what);
  }
}

template <typename T>
static inline T checkJniObject(JNIEnv* env, T obj, const char* what) {
  if (env->ExceptionCheck()) {
    if (obj) env->DeleteLocalRef(reinterpret_cast<jobject>(obj));
    throw std::runtime_error(what ? what : "JNI call failed");
  }
  if (!obj) {
    throw std::runtime_error(what ? what : "JNI call returned null");
  }
  return obj;
}

// Converts standard UTF-8 (as used by librime and files) into UTF-16 code
// units for JNI NewString. utfcpp's checked converter rejects malformed input;
// fall back to replacing invalid sequences with U+FFFD so text output never
// aborts or throws on corrupt dictionary data.
static inline std::u16string decodeUtf8(std::string_view input) {
  std::u16string result;
  result.reserve(input.size());
  utf8::utf8to16(input.begin(), input.end(), std::back_inserter(result));
  return result;
}

static inline std::u16string utf8ToUtf16(std::string_view input) {
  try {
    return decodeUtf8(input);
  } catch (const utf8::exception&) {
    return decodeUtf8(utf8::replace_invalid(input));
  }
}

static inline jstring newJavaString(JNIEnv* env, std::string_view value) {
  assert(env);
  const std::u16string utf16 = utf8ToUtf16(value);
  assert(utf16.size() <=
         static_cast<size_t>(std::numeric_limits<jsize>::max()));
  jstring result = env->NewString(reinterpret_cast<const jchar*>(utf16.data()),
                                  static_cast<jsize>(utf16.size()));
  if (env->ExceptionCheck()) {
    if (result) env->DeleteLocalRef(result);
    throw std::runtime_error("NewString failed");
  }
  if (!result) {
    throw std::runtime_error("NewString returned null");
  }
  return result;
}

// Converts Java UTF-16 code units into standard UTF-8 (as expected by
// librime). Lone surrogates are replaced with U+FFFD so malformed Java
// strings cannot produce invalid UTF-8 across the JNI boundary.
static inline std::string utf16ToUtf8(const jchar* input, size_t length) {
  std::string out;
  out.reserve(length);
  for (size_t i = 0; i < length; ++i) {
    uint32_t cp = static_cast<uint16_t>(input[i]);
    if (cp >= 0xD800 && cp <= 0xDBFF) {
      if (i + 1 < length) {
        const uint32_t trail = static_cast<uint16_t>(input[i + 1]);
        if (trail >= 0xDC00 && trail <= 0xDFFF) {
          cp = 0x10000 + ((cp - 0xD800) << 10) + (trail - 0xDC00);
          ++i;
        } else {
          cp = 0xFFFD;
        }
      } else {
        cp = 0xFFFD;
      }
    } else if (cp >= 0xDC00 && cp <= 0xDFFF) {
      cp = 0xFFFD;
    }
    utf8::append(cp, std::back_inserter(out));
  }
  return out;
}

static inline std::u16string readJavaString(JNIEnv* env, jstring str) {
  const jsize length = env->GetStringLength(str);
  std::u16string utf16(static_cast<size_t>(length), u'\0');
  if (length > 0) {
    env->GetStringRegion(str, 0, length,
                         reinterpret_cast<jchar*>(utf16.data()));
  }
  return utf16;
}

class CString {
 private:
  std::string utf8_;

 public:
  CString(JNIEnv* env, jstring str) {
    assert(env);
    if (!str) {
      throw std::invalid_argument("JNI string must not be null");
    }
    const std::u16string utf16 = readJavaString(env, str);
    utf8_ =
        utf16ToUtf8(reinterpret_cast<const jchar*>(utf16.data()), utf16.size());
  }

  CString(const CString&) = delete;
  CString& operator=(const CString&) = delete;

  operator std::string() const { return utf8_; }
  operator const char*() const { return utf8_.c_str(); }
};

class JString {
 private:
  JNIEnv* env_;
  jstring jstring_ = nullptr;

 public:
  JString(JNIEnv* env, std::string_view value)
      : env_(env), jstring_(newJavaString(env, value)) {}

  JString(JNIEnv* env, const std::string& value)
      : JString(env, std::string_view(value)) {}

  JString(JNIEnv* env, const char* value)
      : JString(env, std::string_view(value)) {}

  ~JString() { env_->DeleteLocalRef(jstring_); }

  JString(const JString&) = delete;
  JString& operator=(const JString&) = delete;

  jstring operator*() const { return jstring_; }
};

template <typename T = jobject>
class JRef {
 private:
  JNIEnv* env_;
  T ref_;

 public:
  JRef(JNIEnv* env, T ref) : env_(env), ref_(ref) {}

  ~JRef() {
    if (ref_) env_->DeleteLocalRef(ref_);
  }

  JRef(const JRef&) = delete;
  JRef& operator=(const JRef&) = delete;

  T get() const { return ref_; }
  T operator*() const { return ref_; }
};

class JEnv {
 private:
  JNIEnv* env = nullptr;
  JavaVM* jvm_;
  bool attached_ = false;

 public:
  explicit JEnv(JavaVM* jvm) : jvm_(jvm) {
    const jint status =
        jvm->GetEnv(reinterpret_cast<void**>(&env), JNI_VERSION_1_6);
    if (status == JNI_EDETACHED) {
      if (jvm->AttachCurrentThread(&env, nullptr) == JNI_OK && env) {
        attached_ = true;
      } else {
        env = nullptr;
      }
    } else if (status != JNI_OK) {
      env = nullptr;
    }
  }

  ~JEnv() {
    if (attached_) jvm_->DetachCurrentThread();
  }

  JEnv(const JEnv&) = delete;
  JEnv& operator=(const JEnv&) = delete;
  JEnv(JEnv&&) = delete;
  JEnv& operator=(JEnv&&) = delete;

  explicit operator bool() const { return env != nullptr; }

  operator JNIEnv*() const { return env; }

  JNIEnv* operator->() const { return env; }
};

class GlobalRefSingleton {
 private:
  static jclass loadClass(JNIEnv* env, const char* name) {
    jclass local = env->FindClass(name);
    if (env->ExceptionCheck()) {
      if (local) env->DeleteLocalRef(local);
      throw std::runtime_error(std::string("FindClass failed: ") + name);
    }
    if (!local) {
      throw std::runtime_error(std::string("FindClass returned null: ") + name);
    }
    jclass global = reinterpret_cast<jclass>(env->NewGlobalRef(local));
    env->DeleteLocalRef(local);
    if (env->ExceptionCheck()) {
      if (global) env->DeleteGlobalRef(global);
      throw std::runtime_error(std::string("NewGlobalRef failed: ") + name);
    }
    if (!global) {
      throw std::runtime_error(std::string("NewGlobalRef returned null: ") +
                               name);
    }
    return global;
  }

  static jmethodID loadMethod(JNIEnv* env, jclass clazz, const char* name,
                              const char* signature) {
    jmethodID method = env->GetMethodID(clazz, name, signature);
    if (env->ExceptionCheck() || !method) {
      throw std::runtime_error(std::string("GetMethodID failed: ") + name);
    }
    return method;
  }

  static jmethodID loadStaticMethod(JNIEnv* env, jclass clazz, const char* name,
                                    const char* signature) {
    jmethodID method = env->GetStaticMethodID(clazz, name, signature);
    if (env->ExceptionCheck() || !method) {
      throw std::runtime_error(std::string("GetStaticMethodID failed: ") +
                               name);
    }
    return method;
  }

  void load(JNIEnv* env) {
    Object = loadClass(env, "java/lang/Object");
    String = loadClass(env, "java/lang/String");
    Integer = loadClass(env, "java/lang/Integer");
    IntegerInit = loadMethod(env, Integer, "<init>", "(I)V");
    Boolean = loadClass(env, "java/lang/Boolean");
    BooleanInit = loadMethod(env, Boolean, "<init>", "(Z)V");

    Rime = loadClass(env, "com/osfans/trime/core/Rime");
    HandleRimeMessage = loadStaticMethod(env, Rime, "handleRimeMessage",
                                         "(I[Ljava/lang/Object;)V");

    CandidateProto = loadClass(env, "com/osfans/trime/core/CandidateProto");
    CandidateProtoInit =
        loadMethod(env, CandidateProto, "<init>",
                   "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;)V");

    CommitProto = loadClass(env, "com/osfans/trime/core/CommitProto");
    CommitProtoInit =
        loadMethod(env, CommitProto, "<init>", "(Ljava/lang/String;)V");

    ContextProto = loadClass(env, "com/osfans/trime/core/ContextProto");
    ContextProtoInit = loadMethod(
        env, ContextProto, "<init>",
        "(Lcom/osfans/trime/core/CompositionProto;Ljava/lang/String;I)V");

    CompositionProto = loadClass(env, "com/osfans/trime/core/CompositionProto");
    CompositionProtoInit =
        loadMethod(env, CompositionProto, "<init>",
                   "(IIIILjava/lang/String;Ljava/lang/String;)V");

    StatusProto = loadClass(env, "com/osfans/trime/core/StatusProto");
    StatusProtoInit =
        loadMethod(env, StatusProto, "<init>",
                   "(Ljava/lang/String;Ljava/lang/String;ZZZZZZZ)V");

    RimeResponse = loadClass(env, "com/osfans/trime/core/RimeResponse");
    RimeResponseInit =
        loadMethod(env, RimeResponse, "<init>",
                   "(Lcom/osfans/trime/core/CommitProto;Lcom/osfans/trime/core/"
                   "CompositionProto;Lcom/osfans/trime/core/Candidates;"
                   "Lcom/osfans/trime/core/StatusProto;)V");

    CandidatesPaged = loadClass(env, "com/osfans/trime/core/Candidates$Paged");
    CandidatesPagedInit =
        loadMethod(env, CandidatesPaged, "<init>",
                   "(ZZZI[Lcom/osfans/trime/core/CandidateProto;)V");

    CandidatesBulk = loadClass(env, "com/osfans/trime/core/Candidates$Bulk");
    CandidatesBulkInit =
        loadMethod(env, CandidatesBulk, "<init>",
                   "(II[Lcom/osfans/trime/core/CandidateProto;)V");

    SchemaListItem = loadClass(env, "com/osfans/trime/core/SchemaItem");
    SchemaListItemInit = loadMethod(env, SchemaListItem, "<init>",
                                    "(Ljava/lang/String;Ljava/lang/String;)V");

    KeyEvent = loadClass(env, "com/osfans/trime/core/RimeKeyEvent");
    KeyEventInit =
        loadMethod(env, KeyEvent, "<init>", "(IILjava/lang/String;)V");
  }

 public:
  JavaVM* jvm;

  jclass Object = nullptr;
  jclass String = nullptr;
  jclass Integer = nullptr;
  jmethodID IntegerInit = nullptr;
  jclass Boolean = nullptr;
  jmethodID BooleanInit = nullptr;
  jclass Rime = nullptr;
  jmethodID HandleRimeMessage = nullptr;
  jclass CandidateProto = nullptr;
  jmethodID CandidateProtoInit = nullptr;
  jclass CommitProto = nullptr;
  jmethodID CommitProtoInit = nullptr;
  jclass ContextProto = nullptr;
  jmethodID ContextProtoInit = nullptr;
  jclass CompositionProto = nullptr;
  jmethodID CompositionProtoInit = nullptr;
  jclass StatusProto = nullptr;
  jmethodID StatusProtoInit = nullptr;
  jclass RimeResponse = nullptr;
  jmethodID RimeResponseInit = nullptr;
  jclass CandidatesPaged = nullptr;
  jmethodID CandidatesPagedInit = nullptr;
  jclass CandidatesBulk = nullptr;
  jmethodID CandidatesBulkInit = nullptr;
  jclass SchemaListItem = nullptr;
  jmethodID SchemaListItemInit = nullptr;
  jclass KeyEvent = nullptr;
  jmethodID KeyEventInit = nullptr;

  GlobalRefSingleton(JavaVM* jvm_, JNIEnv* env) : jvm(jvm_) { load(env); }
};

extern GlobalRefSingleton* GlobalRef;
