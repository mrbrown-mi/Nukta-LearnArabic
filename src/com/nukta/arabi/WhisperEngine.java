package com.nukta.arabi;
import android.content.Context;
import java.io.*;

/** Offline Arabic speech check: Whisper Tiny (multilingual, q5_1) inside the APK,
 *  run by whisper.cpp (MIT). Model asset is copied once to private storage. */
public class WhisperEngine {
 static { System.loadLibrary("nukta_whisper"); }
 public static final String MODEL_ASSET = "ggml-tiny-q5_1.bin";
 public static final long MODEL_SIZE = 32152673L; // ggml-tiny-q5_1.bin, sha256 81871056…c3d7
 private long handle = 0;
 private native long nativeInit(String path);
 private native String nativeTranscribe(long handle, float[] pcm16k);
 private native void nativeFree(long handle);

 public synchronized boolean init(Context ctx) {
  if (handle != 0) return true;
  try {
   File dir = new File(ctx.getFilesDir(), "models"); dir.mkdirs();
   File model = new File(dir, MODEL_ASSET);
   if (!model.exists() || model.length() != MODEL_SIZE) {
    File tmp = new File(dir, MODEL_ASSET + ".tmp");
    try (InputStream in = ctx.getAssets().open(MODEL_ASSET);
         OutputStream out = new BufferedOutputStream(new FileOutputStream(tmp))) {
     byte[] buf = new byte[1 << 16]; int n;
     while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
    }
    if (tmp.length() != MODEL_SIZE) { tmp.delete(); return false; }
    if (model.exists()) model.delete();
    if (!tmp.renameTo(model)) return false;
   }
   handle = nativeInit(model.getAbsolutePath());
   return handle != 0;
  } catch (Throwable t) { return false; }
 }
 /** @return Arabic transcript, or null if the model could not run. */
 public synchronized String transcribe(Context ctx, float[] pcm16k) {
  if (!init(ctx)) return null;
  try {
   String s = nativeTranscribe(handle, pcm16k);
   return s == null ? null : s.trim();
  } catch (Throwable t) { return null; }
 }
}
