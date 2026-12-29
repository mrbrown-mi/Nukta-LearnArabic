package com.nukta.arabi;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/**
 * Remote library (words + phrases) with Elite-Book-proof safeguards:
 * cache-busted fetch, strict validation (any invalid row rejects the whole
 * file with counts - never silently drop rows), atomic replace only after
 * validation, old library kept on any failure, honest errors.
 * Bundled Data arrays are the fallback; cached file works offline.
 * Progress IDs (v_/p_ + Arabic) are untouched by a swap.
 */
public final class Library {
 private Library(){}
 public static final String REMOTE_URL =
  "https://raw.githubusercontent.com/mrbrown-mi/Nukta-LearnArabic/main/library.tsv";
 public static final int BUNDLED_VERSION = 1;
 static final int MAX_BYTES = 5 * 1024 * 1024;
 static final int MIN_WORDS = 100, MIN_PHRASES = 100;
 public static int version = BUNDLED_VERSION;
 public static String source = "bundled"; // bundled | cached | remote

 public static final class Parsed {
  public int version; public String[][] vocab; public String[][] phrases;
 }
 public static final class Result {
  public boolean ok, updated;
  public String error = "";
  public int oldVersion, newVersion, oldWords, newWords, oldPhrases, newPhrases;
 }

 /** Normalize a quiz option label so identical meanings compare equal:
     NFC, trim, collapse spaces, drop trailing punctuation, lowercase. */
 public static String normLabel(String s){
  if(s==null) return "";
  s=java.text.Normalizer.normalize(s,java.text.Normalizer.Form.NFC);
  s=s.trim().replaceAll("\\s+"," ").toLowerCase(java.util.Locale.ROOT);
  while(!s.isEmpty()&&"।.!?؟,;:".indexOf(s.charAt(s.length()-1))>=0)
   s=s.substring(0,s.length()-1).trim();
  return s;
 }
 static boolean hasArabic(String s){
  for(int i=0;i<s.length();i++){char c=s.charAt(i);
   if(c>=0x0600&&c<=0x06FF) return true;}
  return false;
 }

 /** Strict parse. Throws with a counted reason; never drops rows silently. */
 public static Parsed parse(String text) throws Exception {
  if(text==null||text.isEmpty()) throw new Exception("empty file");
  if(text.charAt(0)=='\uFEFF') text=text.substring(1);
  String[] lines=text.replace("\r\n","\n").replace('\r','\n').split("\n",-1);
  int n=lines.length;
  while(n>0&&lines[n-1].isEmpty()) n--; // trailing newline only
  if(n<3) throw new Exception("too few lines: "+n);
  // Line 1: # nukta-library version=N words=W phrases=P
  String magic=lines[0].trim();
  if(!magic.startsWith("# nukta-library"))
   throw new Exception("bad first line (not a Nukta library)");
  int ver=-1,declW=-1,declP=-1;
  for(String tok:magic.split("\\s+")){
   if(tok.startsWith("version=")) ver=parseInt(tok.substring(8));
   if(tok.startsWith("words=")) declW=parseInt(tok.substring(6));
   if(tok.startsWith("phrases=")) declP=parseInt(tok.substring(8));
  }
  if(ver<1) throw new Exception("bad library version");
  if(declW<0||declP<0) throw new Exception("missing declared counts");
  String header="type\tcategory\tarabic\ttranslit\tbengali\tenglish\treply_arabic\treply_translit\treply_bengali";
  if(!lines[1].equals(header)) throw new Exception("bad header row");
  List<String[]> words=new ArrayList<>(), phrases=new ArrayList<>();
  Set<String> seen=new HashSet<>();
  int invalid=0; String firstBad="";
  for(int i=2;i<n;i++){
   String line=lines[i];
   String[] f=line.split("\t",-1);
   String why=null;
   if(line.isEmpty()) why="empty line";
   else if(f.length!=9) why="fields="+f.length+" (need 9)";
   else if(!f[0].equals("word")&&!f[0].equals("phrase")) why="type="+f[0];
   else if(f[1].trim().isEmpty()||f[2].trim().isEmpty()||f[3].trim().isEmpty()
        ||f[4].trim().isEmpty()||f[5].trim().isEmpty()) why="empty required field";
   else if(!hasArabic(f[2])) why="arabic field has no Arabic";
   else if(!seen.add(f[0]+"|"+f[1]+"|"+f[2])) why="duplicate "+f[0]+" "+f[1]+" "+f[2];
   if(why!=null){invalid++; if(firstBad.isEmpty()) firstBad="line "+(i+1)+": "+why; continue;}
   if(f[0].equals("word")) words.add(new String[]{f[1],f[2],f[3],f[4],f[5]});
   else phrases.add(new String[]{f[1],f[2],f[3],f[4],f[5],f[6],f[7],f[8]});
  }
  if(invalid>0)
   throw new Exception(invalid+" invalid row(s) of "+(n-2)+" - whole file rejected. First: "+firstBad);
  if(words.size()!=declW||phrases.size()!=declP)
   throw new Exception("count mismatch: declared "+declW+"/"+declP
     +" but file has "+words.size()+"/"+phrases.size());
  if(words.size()<MIN_WORDS||phrases.size()<MIN_PHRASES)
   throw new Exception("too few rows: "+words.size()+" words, "+phrases.size()+" phrases");
  Parsed p=new Parsed(); p.version=ver;
  p.vocab=words.toArray(new String[0][]);
  p.phrases=phrases.toArray(new String[0][]);
  return p;
 }
 static int parseInt(String s){try{return Integer.parseInt(s.trim());}catch(Exception e){return -1;}}

 static synchronized void apply(Parsed p,String src){
  Data.VOCAB=p.vocab; Data.PHRASES=p.phrases; version=p.version; source=src;
 }

 /** Startup: use cached library offline if valid and not older than bundled. */
 public static boolean loadCached(File cache){
  try{
   if(cache==null||!cache.isFile()||cache.length()==0||cache.length()>MAX_BYTES) return false;
   Parsed p=parse(readFile(cache));
   if(p.version<BUNDLED_VERSION) return false;
   apply(p,"cached"); return true;
  }catch(Exception e){ return false; } // bundled fallback stays
 }

 static String readFile(File f) throws Exception {
  ByteArrayOutputStream out=new ByteArrayOutputStream();
  try(InputStream in=new FileInputStream(f)){
   byte[] buf=new byte[8192]; int r;
   while((r=in.read(buf))>0){out.write(buf,0,r);
    if(out.size()>MAX_BYTES) throw new Exception("file too large");}
  }
  return new String(out.toByteArray(),StandardCharsets.UTF_8);
 }

 /** Cache-busted fetch; https only (http allowed for localhost tests). */
 public static String cacheBustUrl(String baseUrl,long ts){
  return baseUrl+(baseUrl.contains("?")?"&":"?")+"t="+ts;}
 public static String fetchText(String baseUrl) throws Exception {
  String url=cacheBustUrl(baseUrl,System.currentTimeMillis());
  URL u=new URL(url);
  boolean local=u.getHost().equals("127.0.0.1")||u.getHost().equals("localhost");
  if(!u.getProtocol().equals("https")&&!local)
   throw new Exception("refusing non-https library URL");
  HttpURLConnection c=(HttpURLConnection)u.openConnection();
  c.setConnectTimeout(10000); c.setReadTimeout(20000);
  c.setUseCaches(false);
  c.setRequestProperty("Cache-Control","no-cache");
  c.setRequestProperty("Pragma","no-cache");
  c.setRequestProperty("User-Agent","Nukta-Android");
  int code=c.getResponseCode();
  if(code!=200) throw new Exception("server said HTTP "+code
    +(code==404?" (library not published yet)":""));
  ByteArrayOutputStream out=new ByteArrayOutputStream();
  try(InputStream in=c.getInputStream()){
   byte[] buf=new byte[8192]; int r;
   while((r=in.read(buf))>0){out.write(buf,0,r);
    if(out.size()>MAX_BYTES) throw new Exception("library file too large (>5 MB)");}
  } finally { c.disconnect(); }
  if(out.size()==0) throw new Exception("empty download");
  return new String(out.toByteArray(),StandardCharsets.UTF_8);
 }

 /**
   * Full safe update: fetch -> validate -> compare -> atomic write -> apply.
   * On any failure the current library is kept untouched.
   */
 public static Result checkUpdate(String baseUrl,File cache){
  Result r=new Result();
  r.oldVersion=version; r.oldWords=Data.VOCAB.length; r.oldPhrases=Data.PHRASES.length;
  r.newVersion=version; r.newWords=r.oldWords; r.newPhrases=r.oldPhrases;
  try{
   return applyUpdate(fetchText(baseUrl),cache,r);
  }catch(Exception e){
   r.ok=false; r.updated=false;
   r.error=e.getMessage()==null?e.toString():e.getMessage();
   return r;
  }
 }
 /** Validate + compare + atomic write + apply. Old library kept on failure. */
 public static Result applyUpdate(String text,File cache,Result r){
  try{
   Parsed p=parse(text);
   r.newVersion=p.version; r.newWords=p.vocab.length; r.newPhrases=p.phrases.length;
   if(p.version<version)
    throw new Exception("remote library v"+p.version+" is older than current v"+version);
   if(p.version==version){ r.ok=true; r.updated=false; return r; } // already latest
   // Shrink guard: a new library must not quietly lose most content.
   if(p.vocab.length<r.oldWords*0.8||p.phrases.length<r.oldPhrases*0.8)
    throw new Exception("new library has far fewer rows ("
      +p.vocab.length+"/"+p.phrases.length+" vs current "
      +r.oldWords+"/"+r.oldPhrases+") - rejected");
   // Atomic replace: write temp beside cache, rename over it, then apply.
   File tmp=new File(cache.getParentFile(),cache.getName()+".tmp");
   try(FileOutputStream fos=new FileOutputStream(tmp)){
    fos.write(text.getBytes(StandardCharsets.UTF_8)); fos.getFD().sync();
   }
   if(!tmp.renameTo(cache)){ tmp.delete();
    throw new Exception("could not save new library"); }
   apply(p,"remote");
   r.ok=true; r.updated=true; return r;
  }catch(Exception e){
   r.ok=false; r.updated=false;
   r.error=e.getMessage()==null?e.toString():e.getMessage();
   return r;
  }
 }
}
