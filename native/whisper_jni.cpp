// Nukta JNI wrapper around whisper.cpp (MIT, ggml-org). Arabic forced, offline.
#include <jni.h>
#include <string>
#include <vector>
#include "whisper.h"
extern "C" {
JNIEXPORT jlong JNICALL Java_com_nukta_arabi_WhisperEngine_nativeInit(JNIEnv* env, jobject, jstring path){
  const char* p = env->GetStringUTFChars(path,nullptr);
  whisper_context_params cp = whisper_context_default_params();
  cp.use_gpu = false;
  whisper_context* ctx = whisper_init_from_file_with_params(p, cp);
  env->ReleaseStringUTFChars(path,p);
  return (jlong)ctx;
}
JNIEXPORT jstring JNICALL Java_com_nukta_arabi_WhisperEngine_nativeTranscribe(JNIEnv* env, jobject, jlong handle, jfloatArray audio){
  whisper_context* ctx = (whisper_context*)handle;
  if(!ctx) return env->NewStringUTF("");
  jsize n = env->GetArrayLength(audio);
  std::vector<float> pcm(n);
  env->GetFloatArrayRegion(audio,0,n,pcm.data());
  whisper_full_params fp = whisper_full_default_params(WHISPER_SAMPLING_GREEDY);
  fp.language = "ar";            // Arabic forced
  fp.translate = false;
  fp.no_timestamps = true;
  fp.single_segment = true;
  fp.print_progress = false; fp.print_realtime = false;
  fp.print_special = false; fp.print_timestamps = false;
  fp.n_threads = 4;
  fp.suppress_blank = true;
  if(whisper_full(ctx, fp, pcm.data(), (int)pcm.size())!=0) return env->NewStringUTF("");
  std::string out;
  int seg = whisper_full_n_segments(ctx);
  for(int i=0;i<seg;i++){ const char* t = whisper_full_get_segment_text(ctx,i); if(t) out += t; }
  return env->NewStringUTF(out.c_str());
}
JNIEXPORT void JNICALL Java_com_nukta_arabi_WhisperEngine_nativeFree(JNIEnv*, jobject, jlong handle){
  if(handle) whisper_free((whisper_context*)handle);
}
}
