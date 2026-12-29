package com.nukta.arabi;
import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.*;
import android.graphics.drawable.*;
import android.media.*;
import android.os.*;
import android.speech.tts.TextToSpeech;
import android.text.*;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.text.SimpleDateFormat;
import java.util.*;

/** Nukta - সহজে আরবি শিক্ষা. Daily speaking first for Bengali speakers in Saudi Arabia. */
public class MainActivity extends Activity {
 // Sampled from Mohammad's Meta reference screenshots
 static final int DEEP=0xFF004D4D, TEAL=0xFF00727E, TEAL2=0xFF027379, YELLOW=0xFFF8DB77,
   YELLOW2=0xFFFFD93D, MINT=0xFFEBF7F3, CARD=0xFFFFFFFF, INK=0xFF0B3B3F, MUTED=0xFF5B7A7E,
   LIGHT=0xFFDFF3EE, DARKBG=0xFF0A2426, DARKCARD=0xFF123A3D;
 SharedPreferences p;
 TextToSpeech tts; boolean ttsReady=false, arabicVoice=false;
 String screen="home", prevScreen="home", tab="home";
 String vocabCat="All", phraseCat="All";
 int phraseIdx=0, listenQ=0, listenScore=0, listenTotal=0, quizCorrect=0;
 String quizMode="listening", speakCat="All";
 int quizSession=0, quizAutoFor=-1; String pendingAutoSpeak=null;
 volatile int vadLastSpeechEnd=0;
 List<String[]> quizQ=new ArrayList<>();
 long quizStart=0; List<String[]> quizItems=new ArrayList<>(); List<Boolean> quizResults=new ArrayList<>();
 List<String> quizChosen=new ArrayList<>();
 MediaPlayer player; File recFile; boolean recording=false;
 final WhisperEngine whisper=new WhisperEngine();
 AudioRecord audioRec; Thread recThread; volatile boolean recStop; final java.util.List<Short> pcmBuf=new ArrayList<>();
 FrameLayout root; ScrollView scroll; LinearLayout content, navBar;
 int dp(float v){return Math.round(v*getResources().getDisplayMetrics().density);}
 boolean dark(){return p.getBoolean("dark",false);}
 int bg(){return dark()?DARKBG:MINT;} int card(){return dark()?DARKCARD:CARD;}
 int ink(){return dark()?0xFFE8F6F2:INK;} int muted(){return dark()?0xFFA8C8C2:MUTED;}
 boolean bn(){return p.getString("applang","bn").equals("bn");} // Bengali default; Settings switches whole UI to English
 String L(String en,String bn){return bn()?bn:en;}
 String displayName(){String n=p.getString("name","Guest Learner");
  return n.equals("Guest Learner")?L("Guest Learner","অতিথি শিক্ষার্থী"):n;}

 @Override protected void onCreate(Bundle b){
  super.onCreate(b);
  p=getSharedPreferences("nukta",MODE_PRIVATE);
  // v1.1.1 one-time migration: existing installs (v1.0 English default) move to
  // Bengali UI once; later manual switch in Settings is respected.
  if(!p.getBoolean("lang_migrated_v111",false))
   p.edit().putString("applang","bn").putBoolean("lang_migrated_v111",true).apply();
  Library.loadCached(libraryFile()); // offline cached library, bundled fallback
  registerPredictiveBack();
  tts=new TextToSpeech(this,st->{
   if(st==TextToSpeech.SUCCESS){
    int r=tts.setLanguage(new Locale("ar","SA"));
    arabicVoice=r!=TextToSpeech.LANG_MISSING_DATA&&r!=TextToSpeech.LANG_NOT_SUPPORTED;
    ttsReady=true; applyTtsRate();
    if(pendingAutoSpeak!=null){String a=pendingAutoSpeak;pendingAutoSpeak=null;speak(a);}
   }});
  root=new FrameLayout(this); root.setBackgroundColor(bg());
  scroll=new ScrollView(this); scroll.setFillViewport(true);
  content=new LinearLayout(this); content.setOrientation(LinearLayout.VERTICAL);
  content.setPadding(dp(14),dp(10),dp(14),dp(96));
  scroll.addView(content); root.addView(scroll,new FrameLayout.LayoutParams(-1,-1));
  navBar=new LinearLayout(this); navBar.setOrientation(LinearLayout.HORIZONTAL);
  navBar.setGravity(Gravity.CENTER); navBar.setPadding(dp(6),dp(6),dp(6),dp(8));
  GradientDrawable nd=new GradientDrawable(); nd.setColor(card());
  nd.setCornerRadii(new float[]{dp(26),dp(26),dp(26),dp(26),0,0,0,0});
  navBar.setBackground(nd); navBar.setElevation(dp(10));
  FrameLayout.LayoutParams nlp=new FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM);
  root.addView(navBar,nlp);
  setContentView(root);
  // gesture-bar inset: nav sits perfectly above it, content padded
  root.setOnApplyWindowInsetsListener((v,in)->{
   int bottom=in.getSystemWindowInsetBottom();
   navBar.setPadding(dp(6),dp(6),dp(6),dp(8)+bottom);
   content.setPadding(dp(14),dp(10)+in.getSystemWindowInsetTop(),dp(14),dp(96)+bottom);
   return in;});
  show("home");
  autoLibraryCheck();
 }
 // ---- Remote library (words/phrases) - safe update, Elite lessons ----
 File libraryFile(){return new File(getFilesDir(),"library.tsv");}
 String librarySummary(){return "v"+Library.version+" \u2022 "+Data.VOCAB.length+" "
   +L("words","শব্দ")+" \u2022 "+Data.PHRASES.length+" "+L("phrases","বাক্য");}
 void autoLibraryCheck(){
  long last=p.getLong("lib_last_check",0);
  if(System.currentTimeMillis()-last<6L*3600*1000) return; // at most every 6 hours
  new Thread(()->{
   Library.Result r=Library.checkUpdate(Library.REMOTE_URL,libraryFile());
   p.edit().putLong("lib_last_check",System.currentTimeMillis())
     .putString("lib_last_error",r.ok?"":r.error).apply();
   if(r.updated) runOnUiThread(()->{libraryUpdatedDialog(r); show(screen);});
  }).start();}
 void manualLibraryCheck(){
  toast(L("Checking for new words and phrases...","নতুন শব্দ ও বাক্য খুঁজছি..."));
  new Thread(()->{
   Library.Result r=Library.checkUpdate(Library.REMOTE_URL,libraryFile());
   p.edit().putLong("lib_last_check",System.currentTimeMillis())
     .putString("lib_last_error",r.ok?"":r.error).apply();
   runOnUiThread(()->{
    if(r.updated){libraryUpdatedDialog(r); show(screen);}
    else if(r.ok) new AlertDialog.Builder(this)
      .setTitle(L("Library is up to date","লাইব্রেরি হালনাগাদ আছে"))
      .setMessage(librarySummary())
      .setPositiveButton(L("OK","ঠিক আছে"),null).show();
    else new AlertDialog.Builder(this)
      .setTitle(L("Library update failed","লাইব্রেরি আপডেট হয়নি"))
      .setMessage(L("Your current library is kept safely.\n\nReason: ","আপনার বর্তমান লাইব্রেরি নিরাপদে আছে।\n\nকারণ: ")+r.error)
      .setPositiveButton(L("OK","ঠিক আছে"),null).show();
   });
  }).start();}
 void libraryUpdatedDialog(Library.Result r){
  new AlertDialog.Builder(this)
   .setTitle(L("Library updated","লাইব্রেরি আপডেট হয়েছে"))
   .setMessage(L("Version ","সংস্করণ ")+r.oldVersion+" \u2192 "+r.newVersion+"\n"
     +L("Words: ","শব্দ: ")+r.oldWords+" \u2192 "+r.newWords+"\n"
     +L("Phrases: ","বাক্য: ")+r.oldPhrases+" \u2192 "+r.newPhrases)
   .setPositiveButton(L("OK","ঠিক আছে"),null).show();}
 // ---- Predictive back: ported Elite/Textbook pattern. Only Home exits. ----
 void registerPredictiveBack(){
  if(Build.VERSION.SDK_INT>=33){
   getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
    android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT,()->onBackPressed());}}
 @Override public void onBackPressed(){ if(!handleBack()) super.onBackPressed(); }
 /** @return true if handled (not exit). Regression-tested for every screen. */
 boolean handleBack(){
  switch(screen){
   case "home": return false; // only Home exits
   case "alphabet": case "vocab": case "phrases": case "numbers":
   case "quizdetail":
     show("quizresult"); return true;
   case "detail":
     show(prevScreen.equals("detail")?"home":prevScreen); return true;
   case "speaking": case "listening": case "quizresult": case "lessons": case "quiz":
     show(prevScreen.equals(screen)?"home":prevScreen); return true;
   case "progress": case "profile": case "settings":
     show("home"); return true;
   default: show("home"); return true;
  }}
 void show(String s){
  if(!s.equals(screen)&&isDetail(screen)==false) prevScreen=screen;
  if(isDetail(s)&&!isDetail(screen)) prevScreen=screen;
  screen=s; tab=tabOf(s);
  root.setBackgroundColor(bg()); content.removeAllViews(); scroll.scrollTo(0,0);
  switch(s){
   case "home": home(); break;
   case "lessons": lessons(); break;
   case "alphabet": alphabet(); break;
   case "vocab": vocab(); break;
   case "phrases": phrases(); break;
   case "numbers": numbers(); break;
   case "speaking": speaking(); break;
   case "listening": listening(); break;
   case "quiz": quizHub(); break;
   case "quizresult": quizResult(); break;
   case "detail": detail(); break;
   case "quizdetail": quizDetail(); break;
   case "progress": progress(); break;
   case "profile": profile(); break;
   case "settings": settings(); break;
   default: home();
  }
  buildNav();
 }
 boolean isDetail(String s){return Arrays.asList("alphabet","vocab","phrases","numbers","speaking","listening","quizresult","settings","quiz","detail","quizdetail").contains(s);}
 String tabOf(String s){
  if(s.equals("progress"))return "progress";
  if(s.equals("profile")||s.equals("settings"))return "profile";
  if(s.equals("speaking"))return "speaking";
  if(s.equals("phrases"))return "phrases";
  return "home";}
 // ---- progress state (real only) ----
 Set<String> learned(){return new HashSet<>(p.getStringSet("learned",new HashSet<>()));}
 void markLearned(String id){
  Set<String> s=learned(); if(s.add(id)){
   p.edit().putStringSet("learned",s).putInt("xp",p.getInt("xp",0)+10).apply(); touchDay();}}
 void touchDay(){
  String today=new SimpleDateFormat("yyyy-MM-dd",Locale.US).format(new Date());
  Set<String> days=new HashSet<>(p.getStringSet("days",new HashSet<>()));
  if(days.add(today))p.edit().putStringSet("days",days).apply();}
 int streak(){
  Set<String> days=p.getStringSet("days",new HashSet<>()); int n=0;
  Calendar c=Calendar.getInstance();
  while(true){String d=new SimpleDateFormat("yyyy-MM-dd",Locale.US).format(c.getTime());
   if(days.contains(d)){n++;c.add(Calendar.DAY_OF_YEAR,-1);}else{
    if(n==0){c.add(Calendar.DAY_OF_YEAR,-1);String y=new SimpleDateFormat("yyyy-MM-dd",Locale.US).format(c.getTime());
     if(days.contains(y)){n++;c.add(Calendar.DAY_OF_YEAR,-1);continue;}} break;}}
  return n;}
 int xp(){return p.getInt("xp",0);}
 int level(){return 1+xp()/200;}
 Set<String> saved(){return new HashSet<>(p.getStringSet("saved",new HashSet<>()));}
 void toggleSaved(String id){Set<String> s=saved(); if(!s.remove(id))s.add(id);
  p.edit().putStringSet("saved",s).apply(); toast(s.contains(id)?L("Saved","সংরক্ষিত"):L("Removed","সরানো হয়েছে"));}
 // ---- TTS ----
 void applyTtsRate(){if(ttsReady)tts.setSpeechRate(p.getFloat("rate",0.85f));}
 void speak(String arabic){
  if(!p.getBoolean("audio",true)){toast(L("Audio is off in Settings","সেটিংসে অডিও বন্ধ"));return;}
  if(!ttsReady){toast(L("Voice loading… try again","ভয়েস লোড হচ্ছে… আবার চেষ্টা করুন"));return;}
  if(!arabicVoice){toast(L("No Arabic voice on this phone. Install Arabic TTS in phone Settings → Text-to-speech.","ফোনে আরবি ভয়েস নেই। ফোন সেটিংস → Text-to-speech থেকে আরবি ভয়েস যোগ করুন।"));return;}
  tts.speak(arabic,TextToSpeech.QUEUE_FLUSH,null,"nukta");}
 void speakAutoOnce(String arabic,int questionKey){
  if(quizAutoFor==questionKey)return; quizAutoFor=questionKey;
  if(!ttsReady){pendingAutoSpeak=arabic;return;}
  speak(arabic);}
 void toast(String m){Toast.makeText(this,m,Toast.LENGTH_LONG).show();}
 // ---- UI helpers ----
 GradientDrawable round(int color,float r){GradientDrawable d=new GradientDrawable();
  d.setColor(color);d.setCornerRadius(dp(r));return d;}
 GradientDrawable grad(int c1,int c2,float r){GradientDrawable d=new GradientDrawable(
  GradientDrawable.Orientation.TL_BR,new int[]{c1,c2});d.setCornerRadius(dp(r));return d;}
 TextView tv(String s,float sp,int color,boolean bold){
  TextView t=new TextView(this);t.setText(s);t.setTextSize(sp);t.setTextColor(color);
  if(bold)t.setTypeface(Typeface.DEFAULT_BOLD);t.setLineSpacing(0,1.12f);return t;}
 LinearLayout col(){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.VERTICAL);return l;}
 LinearLayout row(){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.HORIZONTAL);
  l.setGravity(Gravity.CENTER_VERTICAL);return l;}
 LinearLayout cardBox(int color,float r){LinearLayout l=col();l.setBackground(round(color,r));
  l.setPadding(dp(14),dp(11),dp(14),dp(11));l.setElevation(dp(2));return l;}
 void add(View v){content.addView(v);}
 void gap(int h){View v=new View(this);v.setLayoutParams(new LinearLayout.LayoutParams(-1,dp(h)));add(v);}
 void gapIn(LinearLayout parent,int h){View v=new View(this);
  v.setLayoutParams(new LinearLayout.LayoutParams(-1,dp(h)));parent.addView(v);}
 Button pillBtn(String s,int bgc,int fg){
  Button b=new Button(this);b.setText(s);b.setTextColor(fg);b.setAllCaps(false);
  b.setTextSize(15);b.setTypeface(Typeface.DEFAULT_BOLD);b.setBackground(round(bgc,26));
  b.setPadding(dp(20),dp(10),dp(20),dp(10));return b;}
 TextView chip(String s,int bgc,int fg){TextView t=tv(s,12,fg,true);t.setBackground(round(bgc,20));
  t.setPadding(dp(10),dp(4),dp(10),dp(4));return t;}
 ProgressBar bar(int val,int max,int color){
  ProgressBar pb=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);
  pb.setMax(max);pb.setProgress(val);
  pb.getProgressDrawable().setColorFilter(color,PorterDuff.Mode.SRC_IN);
  pb.setLayoutParams(new LinearLayout.LayoutParams(-1,dp(8)));return pb;}
 View speakerBtn(String arabic){
  FrameLayout f=new FrameLayout(this);
  f.setBackground(round(dark()?0xFF1B4A4E:0xFFE2F4EF,20));
  IconView ic=new IconView(this,"speaker",TEAL);ic.setPadding(dp(8),dp(7),dp(8),dp(7));
  f.addView(ic,new FrameLayout.LayoutParams(dp(34),dp(32)));
  f.setOnClickListener(v->speak(arabic));return f;}
 View iconCircle(String name,int fg,int bgc,int size){
  FrameLayout f=new FrameLayout(this);f.setBackground(round(bgc,size/2));
  IconView ic=new IconView(this,name,fg);int pad=dp(size/4);
  ic.setPadding(pad,pad,pad,pad);
  f.addView(ic,new FrameLayout.LayoutParams(dp(size),dp(size)));return f;}
 String catName(String c){ if(!bn())return c;
  switch(c){case "All":return "সব";case "Home":return "বাড়ি";case "Food":return "খাবার";
   case "Family":return "পরিবার";case "Work":return "কাজ";case "Animals":return "প্রাণী";
   case "Body":return "শরীর";case "Time":return "সময়";case "Shop":return "দোকান";
   case "Travel":return "ভ্রমণ";case "Nature":return "প্রকৃতি";case "Greetings":return "সালাম";
   case "Taxi":return "ট্যাক্সি";case "Help":return "সাহায্য";case "Daily":return "দৈনন্দিন";
   case "School":return "স্কুল";case "Health":return "স্বাস্থ্য";case "Emergency":return "জরুরি";
   case "Clothes":return "পোশাক";case "Colors":return "রঙ";case "Weather":return "আবহাওয়া";
   case "Money":return "টাকা-পয়সা";case "Directions":return "দিকনির্দেশ";case "Verbs":return "ক্রিয়া";
   case "Adjectives":return "বিশেষণ";case "Phone":return "ফোন";case "Mosque":return "মসজিদ";
   case "Barber":return "সেলুন";case "Restaurant":return "রেস্টুরেন্ট";case "Hotel":return "হোটেল";
   case "Airport":return "বিমানবন্দর";case "Friends":return "বন্ধু";case "Numbers":return "সংখ্যা";
   case "Question":return "প্রশ্ন";default:return c;}}
 String meaningOf(String[] ph){return bn()?ph[3]:ph[4];}
 void header(String title,String sub,boolean back){
  LinearLayout r=row();
  if(back){TextView bk=tv("‹",30,ink(),true);bk.setGravity(Gravity.CENTER);
   bk.setBackground(round(card(),24));bk.setPadding(dp(14),dp(2),dp(14),dp(6));
   bk.setOnClickListener(v->onBackPressed());r.addView(bk);
   View sp=new View(this);sp.setLayoutParams(new LinearLayout.LayoutParams(dp(12),1));r.addView(sp);}
  LinearLayout tc=col();tc.addView(tv(title,24,ink(),true));tc.addView(tv(sub,13,TEAL,false));
  r.addView(tc,new LinearLayout.LayoutParams(0,-2,1));
  LinearLayout st=row();st.setBackground(round(0xFFFFF0C2,20));st.setPadding(dp(10),dp(5),dp(10),dp(5));
  st.addView(new IconView(this,"flame",0xFFF2994A),new LinearLayout.LayoutParams(dp(16),dp(16)));
  st.addView(tv(" "+streak()+" "+L("Day Streak","দিনের ধারা"),12,0xFF7A5A00,true));
  r.addView(st);add(r);gap(12);}
 void heroCard(String kicker,String big,String translit,String meaning,String arabicSpeak,
               String replyAr,String replyTr,String replyBn,String btnText,Runnable btn){
  LinearLayout h=col();h.setBackground(grad(DEEP,TEAL,24));h.setPadding(dp(16),dp(13),dp(16),dp(13));
  h.setElevation(dp(3));
  TextView k=chip(kicker,0xFFFFF0C2,0xFF6B5200);LinearLayout kr=row();kr.addView(k);h.addView(kr);gapIn(h,10);
  LinearLayout r=row();
  TextView ar=tv(big,30,Color.WHITE,true);ar.setGravity(Gravity.RIGHT);
  ar.setOnClickListener(v->speak(arabicSpeak));
  r.addView(ar,new LinearLayout.LayoutParams(0,-2,1.1f));
  LinearLayout tc=col();tc.setPadding(dp(12),0,0,0);
  tc.addView(tv(translit,22,Color.WHITE,true));
  tc.addView(tv(meaning,16,0xFFBFE8DF,false));
  r.addView(tc,new LinearLayout.LayoutParams(0,-2,1f));h.addView(r);gapIn(h,12);
  LinearLayout r2=row();
  LinearLayout sp=row();sp.setBackground(round(0x33FFFFFF,22));sp.setPadding(dp(12),dp(8),dp(12),dp(8));
  sp.addView(new IconView(this,"speaker",Color.WHITE),new LinearLayout.LayoutParams(dp(18),dp(18)));
  sp.addView(tv(" "+L("Tap to listen","শুনতে ট্যাপ করুন"),13,Color.WHITE,true));
  sp.setOnClickListener(v->speak(arabicSpeak));r2.addView(sp);
  if(replyAr!=null&&!replyAr.isEmpty()){
   View s2=new View(this);s2.setLayoutParams(new LinearLayout.LayoutParams(dp(10),1));r2.addView(s2);
   LinearLayout rc=col();rc.setBackground(round(0x26FFFFFF,18));rc.setPadding(dp(12),dp(8),dp(12),dp(8));
   TextView ra=tv(replyAr,17,Color.WHITE,true);ra.setGravity(Gravity.RIGHT);rc.addView(ra);
   rc.addView(tv(replyBn==null||replyBn.isEmpty()?replyTr:replyTr+" • "+replyBn,12,0xFFD8F2EA,false));
   rc.setOnClickListener(v->speak(replyAr));
   r2.addView(rc,new LinearLayout.LayoutParams(0,-2,1));}
  h.addView(r2);
  if(btnText!=null){gapIn(h,14);Button b=pillBtn(btnText+"  →",YELLOW2,DEEP);
   b.setOnClickListener(v->btn.run());LinearLayout br=row();br.addView(b);h.addView(br);}
  add(h);gap(12);}
 void tip(String en,String bn){
  LinearLayout t=row();t.setBackground(round(dark()?0xFF143C3F:0xFFE3F4EE,18));
  t.setPadding(dp(14),dp(12),dp(14),dp(12));
  t.addView(iconCircle("bulb",Color.WHITE,TEAL2,38));
  LinearLayout tc=col();tc.setPadding(dp(10),0,0,0);
  tc.addView(tv(L("Tip for you","তোমার জন্য টিপস"),14,ink(),true));
  tc.addView(tv(bn()?bn:en,13,muted(),false));
  t.addView(tc,new LinearLayout.LayoutParams(0,-2,1));add(t);gap(12);}
 void progressCard(String title,int done,int total,String art){
  LinearLayout c=cardBox(card(),22);LinearLayout r=row();
  int pct=total==0?0:done*100/total;
  FrameLayout ringF=new FrameLayout(this);
  ringF.addView(new RingView(this,pct),new FrameLayout.LayoutParams(dp(72),dp(72)));
  TextView ringT=tv(pct+"%\n"+done+" / "+total,13,TEAL,true);ringT.setGravity(Gravity.CENTER);
  ringF.addView(ringT,new FrameLayout.LayoutParams(dp(72),dp(72),Gravity.CENTER));
  r.addView(ringF);
  LinearLayout tc=col();tc.setPadding(dp(14),0,0,0);
  tc.addView(tv(title,18,ink(),true));
  tc.addView(tv(done+" "+L("of","এর মধ্যে")+" "+total+" "+L("learned","শেখা হয়েছে"),13,muted(),false));
  gapIn(tc,6);tc.addView(bar(done,Math.max(total,1),TEAL2));gapIn(tc,6);
  tc.addView(tv("✓ "+done+" "+L("Learned","শেখা")+"    ● "+(total-done)+" "+L("Remaining","বাকি"),12,muted(),false));
  r.addView(tc,new LinearLayout.LayoutParams(0,-2,1));
  TextView a=tv(art,26,TEAL,true);a.setGravity(Gravity.RIGHT);
  a.setOnClickListener(v->speak(art));r.addView(a);
  c.addView(r);add(c);gap(12);}
 // ---- HOME ----
 void home(){
  LinearLayout r=row();
  ImageView logo=new ImageView(this);
  logo.setImageResource(getResources().getIdentifier("logo","drawable",getPackageName()));
  r.addView(logo,new LinearLayout.LayoutParams(dp(46),dp(46)));
  LinearLayout tc=col();tc.setPadding(dp(10),0,0,0);
  tc.addView(tv("Nukta",25,ink(),true));
  tc.addView(tv(L("Arabic to Bengali","সহজে আরবি শিক্ষা"),12,muted(),false));
  r.addView(tc,new LinearLayout.LayoutParams(0,-2,1));
  View bell=iconCircle("bell",ink(),card(),44);
  bell.setOnClickListener(v->show("settings"));r.addView(bell);
  add(r);gap(12);
  String name=displayName();
  add(tv(L("Assalamu alaikum!","আসসালামু আলাইকুম!"),25,ink(),true));
  add(tv(L("Hello, ","হ্যালো, ")+name,23,ink(),true));
  add(tv(L("Let's learn Arabic together today","চলো আজ একসাথে আরবি শিখি"),13,muted(),false));gap(12);
  int goal=p.getInt("goal",10);int todayDone=todayCount();
  LinearLayout gr=row();
  LinearLayout gc=cardBox(card(),22);LinearLayout grow=row();
  FrameLayout gring=new FrameLayout(this);
  gring.addView(new RingView(this,goal==0?0:Math.min(todayDone,goal)*100/goal),
    new FrameLayout.LayoutParams(dp(58),dp(58)));
  TextView gt=tv((goal==0?0:Math.min(todayDone,goal)*100/goal)+"%",13,TEAL,true);
  gt.setGravity(Gravity.CENTER);
  gring.addView(gt,new FrameLayout.LayoutParams(dp(58),dp(58),Gravity.CENTER));
  grow.addView(gring);
  LinearLayout gtc=col();gtc.setPadding(dp(10),0,0,0);
  gtc.addView(tv(L("Daily Goal","দৈনিক লক্ষ্য"),16,ink(),true));
  int shownDone=Math.min(todayDone,goal);
  gtc.addView(tv(todayDone>goal
    ?shownDone+" / "+goal+"  •  "+L("Goal done! +","লক্ষ্য পূরণ! +")+(todayDone-goal)
    :shownDone+" / "+goal+" "+L("items today","আজকের আইটেম"),12,muted(),false));
  gapIn(gtc,6);gtc.addView(bar(Math.min(todayDone,goal),goal,TEAL2));
  grow.addView(gtc,new LinearLayout.LayoutParams(0,-2,1));gc.addView(grow);
  gc.setOnClickListener(v->goalDialog());
  gr.addView(gc,new LinearLayout.LayoutParams(0,-2,1.5f));
  View sp=new View(this);sp.setLayoutParams(new LinearLayout.LayoutParams(dp(10),1));gr.addView(sp);
  LinearLayout sc=col();sc.setBackground(grad(0xFFFFC93D,0xFFFFE29A,22));sc.setPadding(dp(14),dp(11),dp(14),dp(11));
  LinearLayout sfr=row();
  sfr.addView(new IconView(this,"flame",0xFFF2994A),new LinearLayout.LayoutParams(dp(24),dp(24)));
  sfr.addView(tv(" "+streak(),22,0xFF6B5200,true));sc.addView(sfr);
  sc.addView(tv(L("Day Streak","দিনের ধারা"),14,0xFF6B5200,true));
  sc.addView(tv(L("Keep it up!","চালিয়ে যাও!"),12,0xFF8A6D1F,false));
  gr.addView(sc,new LinearLayout.LayoutParams(0,-2,1));
  add(gr);gap(14);
  sectionTitle(L("Start Learning","শেখা শুরু করুন"),()->show("lessons"));
  LinearLayout g1=row();
  g1.addView(learnCard("book",L("Vocabulary","শব্দভাণ্ডার"),L("Everyday words","প্রতিদিনের শব্দ"),Data.VOCAB.length+" "+L("words","শব্দ"),0xFFDCEEFF,()->show("vocab")),new LinearLayout.LayoutParams(0,-2,1));
  View s1=new View(this);s1.setLayoutParams(new LinearLayout.LayoutParams(dp(10),1));g1.addView(s1);
  g1.addView(learnCard("اب ت",L("Alphabet","বর্ণমালা"),L("Arabic letters","আরবি বর্ণ"),"28 "+L("letters","বর্ণ"),0xFFFFF0C2,()->show("alphabet")),new LinearLayout.LayoutParams(0,-2,1));
  add(g1);gap(10);
  LinearLayout g2=row();
  g2.addView(learnCard("chat",L("Daily Phrases","দৈনন্দিন বাক্য"),L("Saudi phrases","সৌদি বাক্য"),Data.PHRASES.length+" "+L("phrases","বাক্য"),0xFFD9F2E4,()->show("phrases")),new LinearLayout.LayoutParams(0,-2,1));
  View s2=new View(this);s2.setLayoutParams(new LinearLayout.LayoutParams(dp(10),1));g2.addView(s2);
  g2.addView(learnCard("١٢٣",L("Numbers","সংখ্যা"),L("Arabic numbers","আরবি সংখ্যা"),"0 – 100",0xFFE9E2FF,()->show("numbers")),new LinearLayout.LayoutParams(0,-2,1));
  add(g2);gap(12);
  String[] ph=Data.PHRASES[Math.min(phraseIdx,Data.PHRASES.length-1)];
  heroCard(L("CONTINUE LESSON","পাঠ চালিয়ে যাও"),ph[1],ph[2],meaningOf(ph),ph[1],ph[5],ph[6],bn()?ph[7]:"",
    L("Continue","চালিয়ে যাও"),()->show("phrases"));
  sectionTitle(L("Quick Practice","দ্রুত অনুশীলন"),null);
  LinearLayout q=row();
  q.addView(quickCard("mic",L("Speaking","বলুন"),L("Say it aloud","জোরে বলুন"),()->show("speaking")),new LinearLayout.LayoutParams(0,-2,1));
  View qs=new View(this);qs.setLayoutParams(new LinearLayout.LayoutParams(dp(8),1));q.addView(qs);
  q.addView(quickCard("phones",L("Listening","শুনুন"),L("Listen & choose","শুনে বেছে নিন"),()->startListening()),new LinearLayout.LayoutParams(0,-2,1));
  View qs2=new View(this);qs2.setLayoutParams(new LinearLayout.LayoutParams(dp(8),1));q.addView(qs2);
  q.addView(quickCard("check",L("Quiz","কুইজ"),L("6 quiz modes","৬ ধরনের কুইজ"),()->show("quiz")),new LinearLayout.LayoutParams(0,-2,1));
  add(q);
 }
 int todayCount(){
  String today=new SimpleDateFormat("yyyy-MM-dd",Locale.US).format(new Date());
  return p.getInt("done_"+today,0);}
 void bumpToday(){String today=new SimpleDateFormat("yyyy-MM-dd",Locale.US).format(new Date());
  p.edit().putInt("done_"+today,todayCount()+1).apply();}
 void sectionTitle(String t,Runnable seeAll){
  LinearLayout r=row();r.addView(tv(t,18,ink(),true),new LinearLayout.LayoutParams(0,-2,1));
  if(seeAll!=null){TextView s=tv(L("See all ›","সব দেখুন ›"),14,TEAL,true);
   s.setOnClickListener(v->seeAll.run());r.addView(s);}
  add(r);gap(8);}
 LinearLayout learnCard(String icon,String title,String sub,String count,int tint,Runnable go){
  LinearLayout c=cardBox(card(),20);
  LinearLayout r=row();
  if(icon.equals("اب ت")||icon.equals("١٢٣")){
   TextView ic=tv(icon,17,TEAL,true);ic.setGravity(Gravity.CENTER);
   ic.setBackground(round(dark()?0xFF1B4A4E:tint,26));
   r.addView(ic,new LinearLayout.LayoutParams(dp(48),dp(48)));
  } else r.addView(iconCircle(icon,TEAL,dark()?0xFF1B4A4E:tint,48));
  LinearLayout tc=col();tc.setPadding(dp(10),0,0,0);
  tc.addView(tv(title,15,ink(),true));tc.addView(tv(sub,11,muted(),false));
  r.addView(tc,new LinearLayout.LayoutParams(0,-2,1));c.addView(r);gapIn(c,8);
  LinearLayout cw=row();cw.addView(chip(count,dark()?0xFF1B4A4E:0xFFE8F4F8,TEAL));c.addView(cw);
  c.setOnClickListener(v->go.run());return c;}
 LinearLayout quickCard(String icon,String title,String sub,Runnable go){
  LinearLayout c=cardBox(card(),18);c.setPadding(dp(10),dp(10),dp(10),dp(10));
  LinearLayout r=row();r.addView(iconCircle(icon,TEAL,dark()?0xFF1B4A4E:LIGHT,38));
  LinearLayout tc=col();tc.setPadding(dp(8),0,0,0);
  tc.addView(tv(title,13,ink(),true));tc.addView(tv(sub,10,muted(),false));
  r.addView(tc,new LinearLayout.LayoutParams(0,-2,1));c.addView(r);
  c.setOnClickListener(v->go.run());return c;}
 void goalDialog(){
  String[] opts={"5","10","15","20","30"};
  new AlertDialog.Builder(this).setTitle(L("Daily goal (items)","দৈনিক লক্ষ্য (আইটেম)"))
   .setItems(opts,(d,w)->{p.edit().putInt("goal",Integer.parseInt(opts[w])).apply();show(screen);}).show();}
 void lessons(){
  header(L("Lessons","পাঠ"),L("Daily speaking first","আগে দৈনন্দিন কথা"),true);
  String[][] items={
   {"chat",L("Daily Phrases","দৈনন্দিন বাক্য"),Data.PHRASES.length+" "+L("Saudi phrases","সৌদি বাক্য"),"phrases"},
   {"mic",L("Speaking Practice","বলার অনুশীলন"),Data.PHRASES.length+" "+L("phrases to speak","বাক্য বলুন"),"speaking"},
   {"phones",L("Quiz + Listening","কুইজ + শোনা"),L("6 modes, 10 questions each","৬ ধরন, প্রতিটিতে ১০ প্রশ্ন"),"quiz"},
   {"اب ت",L("Alphabet","বর্ণমালা"),"28 "+L("letters with forms","বর্ণ ও রূপ"),"alphabet"},
   {"book",L("Vocabulary","শব্দভাণ্ডার"),Data.VOCAB.length+" "+L("words","শব্দ"),"vocab"},
   {"١٢٣",L("Numbers","সংখ্যা"),"0 – 100","numbers"}};
  for(String[] it:items){
   LinearLayout c=cardBox(card(),20);LinearLayout r=row();
   if(it[0].equals("اب ت")||it[0].equals("١٢٣")){TextView ic=tv(it[0],17,TEAL,true);ic.setGravity(Gravity.CENTER);
    ic.setBackground(round(dark()?0xFF1B4A4E:LIGHT,24));
    r.addView(ic,new LinearLayout.LayoutParams(dp(46),dp(46)));}
   else r.addView(iconCircle(it[0],TEAL,dark()?0xFF1B4A4E:LIGHT,46));LinearLayout tc=col();tc.setPadding(dp(12),0,0,0);
   tc.addView(tv(it[1],17,ink(),true));tc.addView(tv(it[2],13,muted(),false));
   r.addView(tc,new LinearLayout.LayoutParams(0,-2,1));r.addView(tv("›",24,muted(),true));
   c.addView(r);String dest=it[3];String lt=it[1],ls=it[2];
   c.setOnClickListener(v->lessonDetail(lt,ls,ls,dest,
     dest.equals("phrases")||dest.equals("speaking")?Data.PHRASES[0][1]:
     dest.equals("vocab")?Data.VOCAB[0][1]:dest.equals("alphabet")?Data.ALPHABET[1][0]:
     dest.equals("numbers")?Data.NUMBERS[1][1]:"",
     ls,dest.equals("vocab")?"vocab":dest.equals("alphabet")?"alphabet":
     dest.equals("numbers")?"numbers":"meaning"));
   add(c);gap(10);}
  sectionTitle(L("Phrase Lessons by Topic","বিষয় অনুযায়ী বাক্যের পাঠ"),null);
  for(String cat:catsOf(Data.PHRASES)){
   if(cat.equals("All"))continue;
   int n=0;for(String[] ph:Data.PHRASES)if(ph[0].equals(cat))n++;
   LinearLayout c=cardBox(card(),18);LinearLayout r=row();
   r.addView(iconCircle("chat",TEAL,dark()?0xFF1B4A4E:LIGHT,42));
   LinearLayout tc=col();tc.setPadding(dp(12),0,0,0);
   tc.addView(tv(catName(cat),16,ink(),true));
   tc.addView(tv(n+" "+L("phrases • speak + listen","বাক্য • বলুন + শুনুন"),12,muted(),false));
   r.addView(tc,new LinearLayout.LayoutParams(0,-2,1));r.addView(tv("›",24,muted(),true));
   c.addView(r);final String fc=cat;final int fn=n;
   c.setOnClickListener(v->{phraseCat=fc;speakCat=fc;
     String[] sample=Data.PHRASES[0];
     for(int i=0;i<Data.PHRASES.length;i++)if(Data.PHRASES[i][0].equals(fc)){phraseIdx=i;sample=Data.PHRASES[i];break;}
     lessonDetail(catName(fc),fn+" "+L("phrases • speak + listen","বাক্য • বলুন + শুনুন"),
       fn+" "+L("phrases","বাক্য"),"phrases",sample[1],sample[2]+" • "+meaningOf(sample),"meaning");});
   add(c);gap(8);}
  sectionTitle(L("Word Lessons by Topic","বিষয় অনুযায়ী শব্দের পাঠ"),null);
  for(String cat:catsOf(Data.VOCAB)){
   if(cat.equals("All"))continue;
   int n=0;for(String[] v:Data.VOCAB)if(v[0].equals(cat))n++;
   LinearLayout c=cardBox(card(),18);LinearLayout r=row();
   r.addView(iconCircle("book",TEAL,dark()?0xFF1B4A4E:LIGHT,42));
   LinearLayout tc=col();tc.setPadding(dp(12),0,0,0);
   tc.addView(tv(catName(cat),16,ink(),true));
   tc.addView(tv(n+" "+L("words","শব্দ"),12,muted(),false));
   r.addView(tc,new LinearLayout.LayoutParams(0,-2,1));r.addView(tv("›",24,muted(),true));
   c.addView(r);final String fc=cat;final int fn=n;
   c.setOnClickListener(v->{vocabCat=fc;
     String[] sample=Data.VOCAB[0];
     for(String[] w:Data.VOCAB)if(w[0].equals(fc)){sample=w;break;}
     lessonDetail(catName(fc),fn+" "+L("words","শব্দ"),fn+" "+L("words","শব্দ"),
       "vocab",sample[1],sample[2]+" • "+(bn()?sample[3]:sample[4]),"vocab");});
   add(c);gap(8);}}
 // ---- DETAIL (tap any card -> details about) ----
 // detail: type,arabic,translit,meaning,category,extraLabel,extraArabic,extraText,learnId,quizMode,openDest
 String[] detail=null; int detailPhraseIdx=-1;
 String[] speakOverride=null; String speakLearnId=null;
 void openDetail(String[] d,int phraseIdx){
  detail=d; detailPhraseIdx=phraseIdx; prevScreen=screen; show("detail");}
 String stripArabic(String s){return s.replaceAll("[\\u064B-\\u0652\\u0670]","");}
 String[] examplePhraseFor(String arabic){
  String key=stripArabic(arabic);
  for(String[] ph:Data.PHRASES)if(stripArabic(ph[1]).contains(key))return ph;
  return null;}
 void wordDetail(String[] v){
  String[] ex=examplePhraseFor(v[1]);
  openDetail(new String[]{"word",v[1],v[2],bn()?v[3]:v[4],catName(v[0]),
   ex==null?"":L("Example","উদাহরণ"),ex==null?"":ex[1],
   ex==null?"":ex[2]+" • "+meaningOf(ex),"v_"+v[1],"vocab","vocab"},-1);}
 void phraseDetail(String[] ph,int idx){
  openDetail(new String[]{"phrase",ph[1],ph[2],meaningOf(ph),catName(ph[0]),
   ph[5].isEmpty()?"":L("Reply","উত্তর"),ph[5],
   ph[5].isEmpty()?"":ph[6]+(bn()&&!ph[7].isEmpty()?" • "+ph[7]:""),
   "p_"+ph[1],"meaning","phrases"},idx);}
 void letterDetail(String[] a){
  openDetail(new String[]{"letter",a[0],a[1],bn()?a[2]:L("Arabic letter","আরবি বর্ণ"),
   L("Alphabet","বর্ণমালা"),
   L("Forms (beginning • middle • end) + example","রূপ (শুরু • মাঝ • শেষ) + উদাহরণ"),
   a[6],a[3]+"  "+a[4]+"  "+a[5]+"   •   "+a[6]+" "+a[7]+" • "+(bn()?a[8]:a[9]),
   "a_"+a[0],"alphabet","alphabet"},-1);}
 void numberDetail(String[] n){
  int num=Integer.parseInt(n[0]);
  openDetail(new String[]{"number",n[1],n[2],bn()?n[3]:n[0],
   L("Numbers","সংখ্যা"),L("Arabic digits","আরবি সংখ্যা"),n[1],
   arabicDigits(num)+"  =  "+n[0],"n_"+n[0],"numbers","numbers"},-1);}
 void lessonDetail(String title,String sub,String count,String dest,String sampleArabic,String sampleText,String quizMode){
  openDetail(new String[]{"lesson",sampleArabic,title,sub,count,
   sampleArabic.isEmpty()?"":L("Example","উদাহরণ"),sampleArabic,sampleText,
   "",quizMode,dest},-1);}
 void detail(){
  if(detail==null){show("home");return;}
  String[] d=detail;
  String typeLabel=d[0].equals("word")?L("Word","শব্দ"):d[0].equals("phrase")?L("Phrase","বাক্য"):
   d[0].equals("letter")?L("Letter","বর্ণ"):d[0].equals("number")?L("Number","সংখ্যা"):L("Lesson","পাঠ");
  header(L("Details","বিস্তারিত"),typeLabel+" • "+d[4],true);
  LinearLayout hero=col();hero.setBackground(grad(DEEP,TEAL,24));hero.setPadding(dp(18),dp(18),dp(18),dp(18));
  hero.setGravity(Gravity.CENTER_HORIZONTAL);
  if(!d[1].isEmpty()){
   TextView ar=tv(d[1],d[0].equals("letter")?72:40,Color.WHITE,true);
   ar.setGravity(Gravity.CENTER);ar.setOnClickListener(v->speak(d[1]));hero.addView(ar);
   TextView hint=tv(L("Tap Arabic to listen","শুনতে আরবিতে ট্যাপ করুন"),12,0xFFBFE8DF,false);
   hint.setGravity(Gravity.CENTER);hero.addView(hint);gapIn(hero,8);}
  TextView tr=tv(d[2],24,Color.WHITE,true);tr.setGravity(Gravity.CENTER);hero.addView(tr);
  TextView mn=tv(d[3],18,YELLOW2,true);mn.setGravity(Gravity.CENTER);hero.addView(mn);gapIn(hero,10);
  LinearLayout cr=row();cr.setGravity(Gravity.CENTER);
  cr.addView(chip(d[4],0x33FFFFFF,Color.WHITE));hero.addView(cr);
  add(hero);gap(14);
  if(!d[5].isEmpty()){
   LinearLayout c=cardBox(card(),20);
   c.addView(tv(d[5],13,muted(),true));gapIn(c,6);
   if(!d[6].isEmpty()){TextView ea=tv(d[6],26,TEAL,true);ea.setGravity(Gravity.RIGHT);
    ea.setOnClickListener(v->speak(d[6]));c.addView(ea);}
   if(!d[7].isEmpty())c.addView(tv(d[7],15,ink(),false));
   c.setOnClickListener(v->{if(!d[6].isEmpty())speak(d[6]);});
   add(c);gap(14);}
  boolean isLesson=d[0].equals("lesson");
  if(isLesson){
   Button open=pillBtn(L("Open Lesson","পাঠ খুলুন")+"  →",YELLOW2,DEEP);
   open.setOnClickListener(v->show(d[10]));add(open);gap(10);}
  LinearLayout r1=row();
  Button listen=pillBtn(L("Listen","শুনুন"),TEAL2,Color.WHITE);
  listen.setOnClickListener(v->speak(d[1].isEmpty()?d[6]:d[1]));
  r1.addView(listen,new LinearLayout.LayoutParams(0,-2,1));
  if(!isLesson){
   View s=new View(this);s.setLayoutParams(new LinearLayout.LayoutParams(dp(8),1));r1.addView(s);
   boolean isSaved=saved().contains(d[8]);
   Button save=pillBtn(isSaved?L("Saved ✓","সংরক্ষিত ✓"):L("Save","সংরক্ষণ"),card(),TEAL);
   save.setOnClickListener(v->{toggleSaved(d[8]);show("detail");});
   r1.addView(save,new LinearLayout.LayoutParams(0,-2,1));}
  add(r1);gap(10);
  if(!isLesson){
   boolean isLearned=learned().contains(d[8]);
   Button learn=pillBtn(isLearned?L("Learned ✓","শেখা হয়েছে ✓"):L("Mark Learned","শেখা হয়েছে"),YELLOW2,DEEP);
   learn.setOnClickListener(v->{markLearned(d[8]);bumpToday();show("detail");});
   add(learn);gap(10);}
  LinearLayout r2=row();
  Button speakBtn=pillBtn(L("Speaking Practice","বলার অনুশীলন"),card(),TEAL);
  speakBtn.setOnClickListener(v->{
   if(detailPhraseIdx>=0){phraseIdx=detailPhraseIdx;speakOverride=null;speakLearnId=null;}
   else if(!d[1].isEmpty()){
    speakOverride=new String[]{d[4],d[1],d[2],bn()?d[3]:"",bn()?"":d[3],"","",""};
    speakLearnId=d[8].isEmpty()?null:d[8];}
   show("speaking");});
  r2.addView(speakBtn,new LinearLayout.LayoutParams(0,-2,1));
  View s2=new View(this);s2.setLayoutParams(new LinearLayout.LayoutParams(dp(8),1));r2.addView(s2);
  Button quiz=pillBtn(L("Quiz","কুইজ"),card(),TEAL);
  quiz.setOnClickListener(v->startQuiz(d[9]));
  r2.addView(quiz,new LinearLayout.LayoutParams(0,-2,1));
  add(r2);gap(12);
  tip("Tap the big Arabic to hear it, then say it aloud.","বড় আরবিতে ট্যাপ করে শুনুন, তারপর জোরে বলুন!");}
 // ---- ALPHABET ----
 void alphabet(){
  header(L("Alphabet","বর্ণমালা"),L("Arabic letters","আরবি বর্ণমালা"),true);
  int done=0;for(String[] a:Data.ALPHABET)if(learned().contains("a_"+a[0]))done++;
  progressCard(L("Alphabet Progress","বর্ণমালার অগ্রগতি"),done,28,"اب ت");
  String[] cur=Data.ALPHABET[Math.min(done,27)];
  heroCard(L("NOW LEARNING","এখন শিখছি"),cur[0],cur[1],bn()?cur[2]:L("Arabic letter","আরবি বর্ণ"),cur[0],
    cur[6],cur[7],bn()?cur[8]:cur[9],L("Continue Lesson","পাঠ চালিয়ে যাও"),
    ()->{markLearned("a_"+cur[0]);bumpToday();show("alphabet");});
  sectionTitle(L("All Letters","সব বর্ণ"),null);
  add(tv(L("Arabic alphabet • 28 Letters","আরবি বর্ণমালা • ২৮ বর্ণ"),13,muted(),false));gap(10);
  for(int i=0;i<28;i+=4){
   LinearLayout r=row();
   for(int j=i;j<Math.min(i+4,28);j++){
    String[] a=Data.ALPHABET[j];boolean isDone=learned().contains("a_"+a[0]);
    LinearLayout c=cardBox(isDone?(dark()?0xFF17514D:0xFFDFF6F0):card(),18);
    c.setPadding(dp(8),dp(12),dp(8),dp(12));c.setGravity(Gravity.CENTER_HORIZONTAL);
    TextView lt=tv(a[0],34,TEAL,true);lt.setGravity(Gravity.CENTER);c.addView(lt);
    TextView nm=tv(bn()?a[2]:a[1],14,ink(),true);nm.setGravity(Gravity.CENTER);c.addView(nm);
    TextView bnm=tv((bn()?a[1]:"")+(isDone?"  ✓":""),12,muted(),false);bnm.setGravity(Gravity.CENTER);c.addView(bnm);
    c.setOnClickListener(v->letterDetail(a));
    r.addView(c,new LinearLayout.LayoutParams(0,-2,1));
    if(j<Math.min(i+4,28)-1){View s=new View(this);
     s.setLayoutParams(new LinearLayout.LayoutParams(dp(8),1));r.addView(s);}}
   add(r);gap(8);}
  tip("Listen and repeat each letter out loud.","অক্ষরগুলো শুনে জোরে বলুন!");}
 void letterDialog(String[] a){
  LinearLayout c=col();c.setPadding(dp(20),dp(16),dp(20),dp(8));
  TextView big=tv(a[0],64,TEAL,true);big.setGravity(Gravity.CENTER);big.setOnClickListener(v->speak(a[0]));c.addView(big);
  TextView nm=tv(bn()?a[2]+" • "+a[1]:a[1],20,ink(),true);nm.setGravity(Gravity.CENTER);c.addView(nm);gapIn(c,10);
  c.addView(tv(L("Forms (beginning • middle • end)","রূপ (শুরু • মাঝ • শেষ)"),13,muted(),true));
  TextView forms=tv(a[3]+"    "+a[4]+"    "+a[5],34,ink(),true);
  forms.setGravity(Gravity.CENTER);forms.setOnClickListener(v->speak(a[0]));c.addView(forms);gapIn(c,8);
  c.addView(tv(L("Example","উদাহরণ")+": "+a[6]+"  "+a[7]+" • "+(bn()?a[8]:a[9]),16,ink(),false));
  AlertDialog d=new AlertDialog.Builder(this).setView(c)
   .setPositiveButton(L("Listen","শুনুন"),(x,w)->speak(a[6]))
   .setNeutralButton(L("Learned","শেখা হয়েছে"),(x,w)->{markLearned("a_"+a[0]);bumpToday();show("alphabet");})
   .setNegativeButton(L("Close","বন্ধ"),null).create();
  d.show();speak(a[0]);}
 // ---- VOCAB ----
 void vocab(){
  header(L("Vocabulary","শব্দভাণ্ডার"),L("Everyday words","প্রতিদিনের শব্দ"),true);
  int done=0;for(String[] v:Data.VOCAB)if(learned().contains("v_"+v[1]))done++;
  progressCard(L("Vocabulary Progress","শব্দের অগ্রগতি"),done,Data.VOCAB.length,"كِتَاب مَاء");
  String[] cur=null;for(String[] v:Data.VOCAB)if(!learned().contains("v_"+v[1])){cur=v;break;}
  if(cur==null)cur=Data.VOCAB[0];
  final String[] fcur=cur;
  heroCard(L("NOW LEARNING","এখন শিখছি"),cur[1],cur[2],bn()?cur[3]:cur[4],cur[1],
    "","","",L("Mark Learned","শেখা হয়েছে"),()->{markLearned("v_"+fcur[1]);bumpToday();show("vocab");});
  sectionTitle(L("All Words","সব শব্দ"),null);
  catChips(catsOf(Data.VOCAB),vocabCat,c->{vocabCat=c;show("vocab");});
  List<String[]> list=new ArrayList<>();
  for(String[] v:Data.VOCAB)if(vocabCat.equals("All")||v[0].equals(vocabCat))list.add(v);
  gridWords(list);
  tip("Learn 5 words a day and use them in a sentence.","প্রতিদিন ৫টি শব্দ শিখুন এবং বাক্যে ব্যবহার করুন!");}
 List<String> catsOf(String[][] data){List<String> c=new ArrayList<>();c.add("All");
  for(String[] r:data)if(!c.contains(r[0]))c.add(r[0]);return c;}
 interface CatPick{void pick(String c);}
 void catChips(List<String> cats,String sel,CatPick pick){
  HorizontalScrollView hs=new HorizontalScrollView(this);hs.setHorizontalScrollBarEnabled(false);
  LinearLayout r=row();
  for(String c:cats){TextView t=chip(catName(c),c.equals(sel)?DEEP:card(),c.equals(sel)?Color.WHITE:ink());
   t.setTextSize(14);t.setPadding(dp(16),dp(8),dp(16),dp(8));
   LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-2,-2);lp.rightMargin=dp(8);
   t.setOnClickListener(v->pick.pick(c));r.addView(t,lp);}
  hs.addView(r);add(hs);gap(12);}
 void gridWords(List<String[]> list){
  for(int i=0;i<list.size();i+=3){
   LinearLayout r=row();
   for(int j=i;j<Math.min(i+3,list.size());j++){
    String[] v=list.get(j);boolean isDone=learned().contains("v_"+v[1]);
    LinearLayout c=cardBox(isDone?(dark()?0xFF17514D:0xFFDFF6F0):card(),18);
    c.setPadding(dp(8),dp(12),dp(8),dp(12));c.setGravity(Gravity.CENTER_HORIZONTAL);
    TextView ar=tv(v[1],25,TEAL,true);ar.setGravity(Gravity.CENTER);c.addView(ar);
    TextView tr=tv(v[2],13,ink(),true);tr.setGravity(Gravity.CENTER);c.addView(tr);
    TextView mn=tv(bn()?v[3]:v[4],12,muted(),false);mn.setGravity(Gravity.CENTER);c.addView(mn);
    LinearLayout br=row();br.setGravity(Gravity.CENTER);
    br.addView(speakerBtn(v[1]));
    View sv=iconCircle("bookmark",saved().contains("v_"+v[1])?0xFFF2994A:muted(),0x00000000,30);
    sv.setOnClickListener(x->{toggleSaved("v_"+v[1]);show(screen);});br.addView(sv);
    c.addView(br);
    c.setOnClickListener(x->wordDetail(v));
    r.addView(c,new LinearLayout.LayoutParams(0,-2,1));
    if(j<Math.min(i+3,list.size())-1){View s=new View(this);
     s.setLayoutParams(new LinearLayout.LayoutParams(dp(8),1));r.addView(s);}}
   add(r);gap(8);}}
 // ---- PHRASES ----
 void phrases(){
  header(L("Daily Phrases","দৈনন্দিন বাক্য"),L("Saudi daily phrases","সৌদি দৈনন্দিন বাক্য"),true);
  int done=0;for(String[] ph:Data.PHRASES)if(learned().contains("p_"+ph[1]))done++;
  progressCard(L("Phrase Progress","বাক্যের অগ্রগতি"),done,Data.PHRASES.length,"كَيْفَ حَالُكَ؟");
  String[] cur=Data.PHRASES[Math.min(phraseIdx,Data.PHRASES.length-1)];
  heroCard(L("NOW LEARNING","এখন শিখছি"),cur[1],cur[2],meaningOf(cur),cur[1],
    cur[5],cur[6],cur[7],L("Next Phrase","পরের বাক্য"),
    ()->{markLearned("p_"+cur[1]);bumpToday();phraseIdx=(phraseIdx+1)%Data.PHRASES.length;show("phrases");});
  sectionTitle(L("All Phrases","সব বাক্য"),null);
  catChips(catsOf(Data.PHRASES),phraseCat,c->{phraseCat=c;show("phrases");});
  List<Integer> idx=new ArrayList<>();
  for(int i=0;i<Data.PHRASES.length;i++)
   if(phraseCat.equals("All")||Data.PHRASES[i][0].equals(phraseCat))idx.add(i);
  for(int i=0;i<idx.size();i+=2){
   LinearLayout r=row();
   for(int j=i;j<Math.min(i+2,idx.size());j++){
    int id=idx.get(j);String[] ph=Data.PHRASES[id];
    boolean isDone=learned().contains("p_"+ph[1]);
    LinearLayout c=cardBox(isDone?(dark()?0xFF17514D:0xFFDFF6F0):card(),18);
    c.setPadding(dp(12),dp(12),dp(12),dp(12));
    TextView ar=tv(ph[1],21,TEAL,true);ar.setGravity(Gravity.RIGHT);c.addView(ar);
    c.addView(tv(ph[2],13,ink(),true));
    c.addView(tv(meaningOf(ph),12,muted(),false));
    LinearLayout br=row();br.addView(speakerBtn(ph[1]));
    View sv=iconCircle("bookmark",saved().contains("p_"+ph[1])?0xFFF2994A:muted(),0x00000000,30);
    sv.setOnClickListener(x->{toggleSaved("p_"+ph[1]);show(screen);});br.addView(sv);
    c.addView(br);
    c.setOnClickListener(x->phraseDetail(ph,id));
    r.addView(c,new LinearLayout.LayoutParams(0,-2,1));
    if(j<Math.min(i+2,idx.size())-1){View s=new View(this);
     s.setLayoutParams(new LinearLayout.LayoutParams(dp(8),1));r.addView(s);}}
   add(r);gap(8);}
  tip("Try speaking each phrase aloud every day.","প্রতিদিন প্রতিটি বাক্য জোরে বলে অনুশীলন করুন!");}
 // ---- NUMBERS ----
 void numbers(){
  header(L("Numbers","সংখ্যা"),L("Arabic numbers","আরবি সংখ্যা"),true);
  LinearLayout hero=col();hero.setBackground(grad(DEEP,TEAL,24));hero.setPadding(dp(18),dp(16),dp(18),dp(16));
  hero.addView(tv(L("Numbers","সংখ্যা"),22,Color.WHITE,true));
  hero.addView(tv("0 – 100",14,0xFFBFE8DF,false));gapIn(hero,10);
  int done=0;for(String[] n:Data.NUMBERS)if(learned().contains("n_"+n[0]))done++;
  hero.addView(tv(L("Your Progress","তোমার অগ্রগতি")+"   "+done+" / 101",13,Color.WHITE,true));
  gapIn(hero,6);hero.addView(bar(done,101,YELLOW2));
  add(hero);gap(14);
  int[] colors={0xFF0E9594,0xFFFFC93D,0xFF8B5CF6,0xFFF15B7A,0xFF2D9CDB,0xFF27AE60,0xFFF2994A,0xFF56CCF2,0xFFEB5757,0xFF00727E};
  for(String[] n:Data.NUMBERS){
   int num=Integer.parseInt(n[0]);
   LinearLayout c=cardBox(card(),16);c.setPadding(dp(12),dp(9),dp(12),dp(9));
   LinearLayout r=row();
   TextView badge=tv(n[0],15,Color.WHITE,true);badge.setGravity(Gravity.CENTER);
   badge.setBackground(round(colors[num%10],22));badge.setPadding(dp(12),dp(8),dp(12),dp(8));
   r.addView(badge);
   TextView arNum=tv(arabicDigits(num),24,TEAL,true);arNum.setPadding(dp(12),0,dp(6),0);r.addView(arNum);
   LinearLayout tc=col();
   tc.addView(tv(bn()?n[1]+"  "+n[3]:n[1],16,ink(),true));
   tc.addView(tv(n[2],12,muted(),false));
   r.addView(tc,new LinearLayout.LayoutParams(0,-2,1));
   r.addView(speakerBtn(n[1]));
   if(learned().contains("n_"+n[0]))r.addView(tv(" ✓",16,TEAL,true));
   c.addView(r);
   c.setOnClickListener(v->numberDetail(n));
   add(c);gap(6);}
  Button prac=pillBtn(L("Practice Numbers","সংখ্যা অনুশীলন করুন")+"  →",TEAL2,Color.WHITE);
  prac.setOnClickListener(v->startQuiz("numbers"));
  add(prac);gap(12);
  tip("Listen & Repeat!","টিপস: শুনুন ও পুনরাবৃত্তি করুন!");}
 String arabicDigits(int n){
  String s=String.valueOf(n);StringBuilder b=new StringBuilder();
  for(char ch:s.toCharArray())b.append((char)('٠'+(ch-'0')));return b.toString();}
 // ---- SPEAKING ----
 TextView speakStatus, speakResult; LinearLayout speakWords, speakActions; Button playMineBtn, matchedBtn;
 String[] speakCur; boolean speakBusy=false;
 void speaking(){
  header(L("Speaking","বলার অনুশীলন"),L("Speak and check","বলুন ও যাচাই করুন"),true);
  catChips(catsOf(Data.PHRASES),speakCat,c->{speakCat=c;speakOverride=null;speakLearnId=null;
    List<Integer> set=speakSet(); if(!set.contains(phraseIdx)&&!set.isEmpty())phraseIdx=set.get(0);
    show("speaking");});
  String[] cur=speakOverride!=null?speakOverride:
    Data.PHRASES[Math.min(phraseIdx,Data.PHRASES.length-1)]; speakCur=cur;
  heroCard(L("NOW SPEAKING","এখন বলুন"),cur[1],cur[2],meaningOf(cur),cur[1],
    cur[5],cur[6],bn()?cur[7]:"",null,null);
  LinearLayout c=cardBox(card(),22);c.setGravity(Gravity.CENTER_HORIZONTAL);
  TextView tapT=tv(L("Tap mic, speak — stops by itself","মাইকে ট্যাপ করে বলুন — নিজে থামবে"),14,ink(),true);
  tapT.setGravity(Gravity.CENTER);c.addView(tapT);gapIn(c,6);
  WaveView wave=new WaveView(this);c.addView(wave,new LinearLayout.LayoutParams(-1,dp(34)));
  gapIn(c,8);
  LinearLayout r=row();r.setGravity(Gravity.CENTER);
  LinearLayout listen=col();listen.setGravity(Gravity.CENTER_HORIZONTAL);
  listen.addView(iconCircle("speaker",TEAL,dark()?0xFF1B4A4E:LIGHT,46));
  TextView ll=tv(L("Listen","শুনুন"),12,TEAL,true);ll.setGravity(Gravity.CENTER);listen.addView(ll);
  listen.setOnClickListener(v->speak(cur[1]));r.addView(listen);
  FrameLayout micF=new FrameLayout(this);micF.setBackground(round(YELLOW2,42));
  IconView micIc=new IconView(this,"mic",DEEP);micIc.setPadding(dp(24),dp(22),dp(24),dp(22));
  micF.addView(micIc,new FrameLayout.LayoutParams(dp(84),dp(84)));
  LinearLayout.LayoutParams mlp=new LinearLayout.LayoutParams(-2,-2);
  mlp.leftMargin=dp(30);mlp.rightMargin=dp(30);r.addView(micF,mlp);
  LinearLayout again=col();again.setGravity(Gravity.CENTER_HORIZONTAL);
  again.addView(iconCircle("again",TEAL,dark()?0xFF1B4A4E:LIGHT,46));
  TextView al=tv(L("Try again","আবার চেষ্টা"),12,TEAL,true);al.setGravity(Gravity.CENTER);again.addView(al);
  again.setOnClickListener(v->show("speaking"));r.addView(again);
  c.addView(r);gapIn(c,8);
  speakStatus=tv(L("Tap mic and say the phrase. It stops automatically when you finish.",
    "মাইকে ট্যাপ করে বাক্যটি বলুন। শেষ হলে নিজে থেমে যাবে।"),12,muted(),false);
  speakStatus.setGravity(Gravity.CENTER);c.addView(speakStatus);
  speakResult=tv("",15,ink(),true);speakResult.setGravity(Gravity.CENTER);c.addView(speakResult);
  speakWords=row();speakWords.setGravity(Gravity.CENTER);c.addView(speakWords);
  micF.setOnClickListener(v->toggleRecord(cur));
  add(c);gap(12);
  // ONE static action row (duplicate Play mine/Matched bug fix): created once here,
  // only visibility changes; nothing is appended per attempt.
  speakActions=row();speakActions.setVisibility(View.GONE);
  playMineBtn=pillBtn(L("Play mine","আমারটা শুনুন"),TEAL2,Color.WHITE);
  playMineBtn.setOnClickListener(v->playMine());
  speakActions.addView(playMineBtn,new LinearLayout.LayoutParams(0,-2,1));
  View as=new View(this);as.setLayoutParams(new LinearLayout.LayoutParams(dp(8),1));speakActions.addView(as);
  matchedBtn=pillBtn(L("Matched","মিলেছে"),YELLOW2,DEEP);
  matchedBtn.setOnClickListener(v->{markLearned(speakLearnId!=null?speakLearnId:"p_"+speakCur[1]);bumpToday();
   speakResult.setText(L("Self-checked. Well done!","নিজে যাচাই করেছো। দারুণ!"));
   matchedBtn.setVisibility(View.GONE);});
  speakActions.addView(matchedBtn);
  add(speakActions);gap(12);
  LinearLayout br=row();
  Button prev=pillBtn(L("Repeat","আবার"),card(),TEAL);
  prev.setOnClickListener(v->speak(cur[1]));br.addView(prev);
  View s2=new View(this);s2.setLayoutParams(new LinearLayout.LayoutParams(dp(8),1));br.addView(s2);
  Button next=pillBtn(L("Next Phrase","পরের বাক্য")+"  →",YELLOW2,DEEP);
  next.setOnClickListener(v->{speakOverride=null;speakLearnId=null;phraseIdx=nextInSet(1);show("speaking");});
  br.addView(next,new LinearLayout.LayoutParams(0,-2,1));
  View s3=new View(this);s3.setLayoutParams(new LinearLayout.LayoutParams(dp(8),1));br.addView(s3);
  Button save=pillBtn(L("Save","সংরক্ষণ"),card(),TEAL);
  save.setOnClickListener(v->toggleSaved(speakLearnId!=null?speakLearnId:"p_"+cur[1]));
  br.addView(save);add(br);gap(12);
  sectionTitle(L("Up Next","পরবর্তী"),null);
  List<Integer> set=speakSet(); int pos=Math.max(0,set.indexOf(phraseIdx));
  for(int k=1;k<=2;k++){
   final int nxIdx=set.get((pos+k)%set.size());String[] nx=Data.PHRASES[nxIdx];
   LinearLayout nc=cardBox(card(),18);LinearLayout nr=row();
   nr.addView(tv(String.valueOf(k+1),14,TEAL,true));
   LinearLayout tc=col();tc.setPadding(dp(12),0,0,0);
   tc.addView(tv(nx[1],19,TEAL,true));
   tc.addView(tv(bn()?nx[2]+" • "+nx[3]:nx[2],12,muted(),false));
   nr.addView(tc,new LinearLayout.LayoutParams(0,-2,1));nr.addView(speakerBtn(nx[1]));
   nc.addView(nr);nc.setOnClickListener(v->phraseDetail(nx,nxIdx));add(nc);gap(8);}
  tip("Speak slowly and clearly.","তাড়াহুড়ো না করে ধীরে ও স্পষ্টভাবে বলুন!");}
 List<Integer> speakSet(){List<Integer> set=new ArrayList<>();
  for(int i=0;i<Data.PHRASES.length;i++)
   if(speakCat.equals("All")||Data.PHRASES[i][0].equals(speakCat))set.add(i);
  return set;}
 int nextInSet(int dir){List<Integer> set=speakSet();
  int pos=set.indexOf(phraseIdx); if(pos<0)pos=0;
  return set.get((pos+dir+set.size())%set.size());}
 void toggleRecord(String[] cur){
  if(speakBusy)return;
  if(recording){stopRecordAndCheck(cur);return;}
  if(checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED){
   requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO},7);return;}
  int minBuf=AudioRecord.getMinBufferSize(16000,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT);
  try{
   audioRec=new AudioRecord(MediaRecorder.AudioSource.MIC,16000,
     AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT,Math.max(minBuf,8192));
   if(audioRec.getState()!=AudioRecord.STATE_INITIALIZED)throw new Exception("mic");
  }catch(Exception e){speakStatus.setText(L("Mic error. Check permission.","মাইক সমস্যা। অনুমতি দেখুন।"));return;}
  pcmBuf.clear();recStop=false;recording=true;
  speakStatus.setText(L("Listening… speak now — stops automatically","শুনছি… এখন বলুন — নিজে থামবে"));
  speakResult.setText("");speakWords.removeAllViews();speakActions.setVisibility(View.GONE);
  vadLastSpeechEnd=0;
  audioRec.startRecording();
  recThread=new Thread(()->{
   short[] buf=new short[2048]; // 128ms frames at 16kHz
   double noise=0; int frames=0,speechFrames=0,silenceFrames=0; boolean heardSpeech=false;
   while(!recStop&&pcmBuf.size()<16000*10){
    int n=audioRec.read(buf,0,buf.length);
    if(n<=0)break;
    synchronized(pcmBuf){for(int i=0;i<n;i++)pcmBuf.add(buf[i]);}
    double sum=0; for(int i=0;i<n;i++){double v=buf[i]/32768.0;sum+=v*v;}
    double rms=Math.sqrt(sum/n); frames++;
    // adaptive noise floor from the first ~0.6s before speech starts
    if(!heardSpeech&&frames<=5)noise=Math.max(noise,rms);
    double threshold=Math.max(0.012,noise*3.0);
    if(rms>threshold){
     speechFrames++; silenceFrames=0;
     if(speechFrames>=3)heardSpeech=true; // ~0.4s of real speech
     if(heardSpeech)vadLastSpeechEnd=pcmBuf.size();
    } else if(heardSpeech){
     silenceFrames++;
     // finished speaking: ~1.2s of silence after speech -> auto-stop + check
     if(silenceFrames>=10&&!recStop){
      runOnUiThread(()->{if(recording&&screen.equals("speaking"))stopRecordAndCheck(cur);});
      break;}
    }
   }
  });recThread.start();
  // auto-stop at 10s
  new Handler(Looper.getMainLooper()).postDelayed(()->{
   if(recording&&screen.equals("speaking"))stopRecordAndCheck(cur);},10500);}
 void stopRecordAndCheck(String[] cur){
  if(!recording)return; recording=false;recStop=true;speakBusy=true;
  try{audioRec.stop();audioRec.release();}catch(Exception ignored){}
  float[] pcm; synchronized(pcmBuf){
   int keep=pcmBuf.size();
   if(vadLastSpeechEnd>0)keep=Math.min(keep,vadLastSpeechEnd+4800);
   pcm=new float[keep];
   for(int i=0;i<pcm.length;i++)pcm[i]=pcmBuf.get(i)/32768f;}
  saveWav(pcm);
  if(pcm.length<16000/2){speakBusy=false;
   speakStatus.setText(L("Too short. Tap mic and say the whole phrase.",
     "খুব ছোট হয়েছে। মাইকে ট্যাপ করে পুরো বাক্যটি বলুন।"));return;}
  speakStatus.setText(L("Checking your Arabic…","তোমার আরবি যাচাই হচ্ছে…"));
  new Thread(()->{
   String heard=whisper.transcribe(this,pcm); // Whisper Tiny inside APK, Arabic, offline
   runOnUiThread(()->{speakBusy=false;
    if(!screen.equals("speaking"))return;
    speakActions.setVisibility(View.VISIBLE);
    if(heard==null||heard.isEmpty()){
     // Fallback only if the bundled model cannot run: honest self-check, no fake score.
     speakStatus.setText(L("Could not check this time. Play yours, compare, then tap Matched.",
       "এবার যাচাই করা যায়নি। নিজেরটা শুনে মিলিয়ে ‘মিলেছে’ ট্যাপ করুন।"));
     matchedBtn.setVisibility(View.VISIBLE);return;}
    matchedBtn.setVisibility(View.GONE);
    int score=wordMatch(cur[1],heard);
    speakStatus.setText(L("You said: ","তুমি বলেছো: ")+heard);
    speakResult.setText((score>=70?L("Great pronunciation!","দারুণ বলেছো!"):
      score>=40?L("Good try — listen and repeat.","ভালো চেষ্টা — শুনে আবার বলুন।"):
      L("Listen first, then try again.","আগে শুনুন, তারপর আবার বলুন।"))
      +"  "+score+"% "+L("word match","শব্দ মিল"));
    speakWords.removeAllViews();
    for(String w:normAr(cur[1]).split("\\s+")){
     boolean hit=wordHit(w,heard);
     TextView chipT=chip(w+(hit?" ✓":" ✕"),hit?0xFFDFF6F0:0xFFFFE9EC,hit?TEAL:0xFFD6455B);
     LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-2,-2);
     lp.rightMargin=dp(6);lp.topMargin=dp(8);speakWords.addView(chipT,lp);}
    if(score>=50){markLearned(speakLearnId!=null?speakLearnId:"p_"+cur[1]);bumpToday();}
    p.edit().putInt("speak_tries",p.getInt("speak_tries",0)+1).apply();touchDay();
   });}).start();}
 void saveWav(float[] pcm){
  try{recFile=new File(getCacheDir(),"speak.wav");
   DataOutputStream o=new DataOutputStream(new BufferedOutputStream(new FileOutputStream(recFile)));
   int dataLen=pcm.length*2;
   o.writeBytes("RIFF");writeIntLE(o,36+dataLen);o.writeBytes("WAVEfmt ");
   writeIntLE(o,16);writeShortLE(o,1);writeShortLE(o,1);writeIntLE(o,16000);
   writeIntLE(o,32000);writeShortLE(o,2);writeShortLE(o,16);
   o.writeBytes("data");writeIntLE(o,dataLen);
   for(float f:pcm)writeShortLE(o,(short)(f*32767));
   o.close();}catch(Exception ignored){}}
 void writeIntLE(DataOutputStream o,int v)throws Exception{
  o.write(v&0xff);o.write((v>>8)&0xff);o.write((v>>16)&0xff);o.write((v>>24)&0xff);}
 void writeShortLE(DataOutputStream o,int v)throws Exception{o.write(v&0xff);o.write((v>>8)&0xff);}
 void playMine(){
  if(recFile==null||!recFile.exists())return;
  try{if(player!=null)player.release();
   player=new MediaPlayer();player.setDataSource(recFile.getAbsolutePath());
   player.prepare();player.start();}catch(Exception e){toast(L("Cannot play recording","রেকর্ডিং চালানো যাচ্ছে না"));}}
 String normAr(String s){return s.replaceAll("[\\u064B-\\u0652\\u0670]","")
  .replaceAll("[؟?،,.!]","").replace('ة','ه').replace('ى','ي')
  .replaceAll("[إأآ]","ا").trim();}
 String stripClitic(String w){
  if(w.startsWith("ال")&&w.length()>3)w=w.substring(2);
  if(w.length()>3&&(w.charAt(0)=='ب'||w.charAt(0)=='و'||w.charAt(0)=='ل'))
   w=stripClitic(w.substring(1));
  return w;}
 int lev(String a,String b){
  int[] prev=new int[b.length()+1];
  for(int j=0;j<=b.length();j++)prev[j]=j;
  for(int i=1;i<=a.length();i++){int[] cur=new int[b.length()+1];cur[0]=i;
   for(int j=1;j<=b.length();j++)
    cur[j]=Math.min(Math.min(cur[j-1]+1,prev[j]+1),prev[j-1]+(a.charAt(i-1)==b.charAt(j-1)?0:1));
   prev=cur;}
  return prev[b.length()];}
 boolean wordHit(String target,String heard){
  String t=stripClitic(normAr(target));
  for(String h:normAr(heard).split("\\s+")){
   String hh=stripClitic(h);
   if(hh.equals(t))return true;
   int max=Math.max(t.length(),hh.length());
   if(max>0&&1.0-(double)lev(t,hh)/max>=0.62)return true;}
  return false;}
 int wordMatch(String target,String heard){
  String[] t=normAr(target).split("\\s+");if(t.length==0)return 0;int hit=0;
  for(String w:t)if(!w.isEmpty()&&wordHit(w,heard))hit++;
  return hit*100/t.length;}
 // ---- QUIZ: hub + 5 modes, real scoring/review ----
 void quizHub(){
  header(L("Quiz","কুইজ"),L("Choose a quiz mode","কুইজের ধরন বেছে নিন"),true);
  String[][] modes={
   {"chat",L("Meaning Quiz","অর্থের কুইজ"),L("Arabic phrase → choose meaning","আরবি বাক্য → অর্থ বেছে নিন"),"meaning"},
   {"book",L("Arabic Quiz","আরবি কুইজ"),L("Meaning → choose Arabic","অর্থ → আরবি বেছে নিন"),"arabic"},
   {"phones",L("Listening Quiz","শোনার কুইজ"),L("Listen → choose meaning","শুনে অর্থ বেছে নিন"),"listening"},
   {"book",L("Words Quiz","শব্দের কুইজ"),L("Arabic word → choose meaning","আরবি শব্দ → অর্থ বেছে নিন"),"vocab"},
   {"target",L("Numbers Quiz","সংখ্যার কুইজ"),L("Arabic number → choose name","আরবি সংখ্যা → নাম বেছে নিন"),"numbers"},
   {"check",L("Alphabet Quiz","বর্ণের কুইজ"),L("Letter → choose name","বর্ণ → নাম বেছে নিন"),"alphabet"}};
  for(String[] m:modes){
   LinearLayout c=cardBox(card(),20);LinearLayout r=row();
   r.addView(iconCircle(m[0],TEAL,dark()?0xFF1B4A4E:LIGHT,48));
   LinearLayout tc=col();tc.setPadding(dp(12),0,0,0);
   tc.addView(tv(m[1],17,ink(),true));tc.addView(tv(m[2],13,muted(),false));
   r.addView(tc,new LinearLayout.LayoutParams(0,-2,1));r.addView(tv("›",24,muted(),true));
   c.addView(r);String mode=m[3];
   c.setOnClickListener(v->startQuiz(mode));
   add(c);gap(10);}
  tip("10 questions each. Score and review are real.","প্রতিটিতে ১০টি প্রশ্ন। স্কোর ও রিভিউ সত্যিকারের।");}
 void startListening(){startQuiz("listening");}
 // quizQ row: prompt, sub, speakArabic, correctLabel, optA..optD, reviewLabel,
 // learnId(=correct stable ID), optIdA..optIdD. Grading is by stable ID;
 // options are deduped by normalized meaning so identical meanings never
 // appear twice (duplicate-meaning phrases bug, screenshot 9809).
 boolean addOpt(List<String> opts,List<String> ids,String label,String id){
  String n=Library.normLabel(label);
  for(String o:opts) if(Library.normLabel(o).equals(n)) return false;
  opts.add(label); ids.add(id); return true;}
 void shuffleOpts(List<String> opts,List<String> ids,Random rnd){
  for(int i=opts.size()-1;i>0;i--){int j=rnd.nextInt(i+1);
   Collections.swap(opts,i,j); Collections.swap(ids,i,j);}}
 void startQuiz(String mode){
  quizMode=mode;quizSession++;quizAutoFor=-1;quizQ.clear();quizItems.clear();quizResults.clear();quizChosen.clear();
  Random rnd=new Random(System.currentTimeMillis());
  if(mode.equals("numbers")){
   List<Integer> pool=new ArrayList<>();
   for(int i=0;i<Data.NUMBERS.length;i++)pool.add(i);
   Collections.shuffle(pool,rnd);
   for(int k=0;k<10;k++){String[] n=Data.NUMBERS[pool.get(k)];
    List<String> opts=new ArrayList<>(),ids=new ArrayList<>();
    addOpt(opts,ids,bn()?n[3]:n[2],"n_"+n[0]);
    while(opts.size()<4){String[] o=Data.NUMBERS[rnd.nextInt(Data.NUMBERS.length)];
     addOpt(opts,ids,bn()?o[3]:o[2],"n_"+o[0]);}
    shuffleOpts(opts,ids,rnd);
    quizQ.add(new String[]{arabicDigits(Integer.parseInt(n[0])),n[1],n[1],bn()?n[3]:n[2],
      opts.get(0),opts.get(1),opts.get(2),opts.get(3),n[0]+" "+n[1],"n_"+n[0],
      ids.get(0),ids.get(1),ids.get(2),ids.get(3),n[1],n[2],bn()?n[3]:n[0]});}
  } else if(mode.equals("alphabet")){
   List<Integer> pool=new ArrayList<>();
   for(int i=0;i<28;i++)pool.add(i);
   Collections.shuffle(pool,rnd);
   for(int k=0;k<10;k++){String[] a=Data.ALPHABET[pool.get(k)];
    List<String> opts=new ArrayList<>(),ids=new ArrayList<>();
    addOpt(opts,ids,bn()?a[2]:a[1],"a_"+a[0]);
    while(opts.size()<4){String[] o=Data.ALPHABET[rnd.nextInt(28)];
     addOpt(opts,ids,bn()?o[2]:o[1],"a_"+o[0]);}
    shuffleOpts(opts,ids,rnd);
    quizQ.add(new String[]{a[0],L("Which letter is this?","এটি কোন বর্ণ?"),a[6],bn()?a[2]:a[1],
      opts.get(0),opts.get(1),opts.get(2),opts.get(3),a[0]+" "+a[1],"a_"+a[0],
      ids.get(0),ids.get(1),ids.get(2),ids.get(3),a[0],a[1],bn()?a[2]:L("Arabic letter","আরবি বর্ণ")});}
  } else if(mode.equals("vocab")){
   List<Integer> pool=new ArrayList<>();
   for(int i=0;i<Data.VOCAB.length;i++)pool.add(i);
   Collections.shuffle(pool,rnd);
   for(int k=0;k<10;k++){String[] v=Data.VOCAB[pool.get(k)];
    List<String> opts=new ArrayList<>(),ids=new ArrayList<>();
    addOpt(opts,ids,bn()?v[3]:v[4],"v_"+v[1]);
    while(opts.size()<4){String[] o=Data.VOCAB[rnd.nextInt(Data.VOCAB.length)];
     addOpt(opts,ids,bn()?o[3]:o[4],"v_"+o[1]);}
    shuffleOpts(opts,ids,rnd);
    quizQ.add(new String[]{v[1],v[2],v[1],bn()?v[3]:v[4],
      opts.get(0),opts.get(1),opts.get(2),opts.get(3),v[1]+" "+v[2],"v_"+v[1],
      ids.get(0),ids.get(1),ids.get(2),ids.get(3),v[1],v[2],bn()?v[3]:v[4]});}
  } else {
   List<Integer> pool=new ArrayList<>();
   for(int i=0;i<Data.PHRASES.length;i++)pool.add(i);
   Collections.shuffle(pool,rnd);
   for(int k=0;k<10;k++){String[] ph=Data.PHRASES[pool.get(k)];quizItems.add(ph);
    List<String> opts=new ArrayList<>(),ids=new ArrayList<>();
    String correct=mode.equals("arabic")?ph[1]:meaningOf(ph);
    addOpt(opts,ids,correct,"p_"+ph[1]);
    while(opts.size()<4){String[] o=Data.PHRASES[rnd.nextInt(Data.PHRASES.length)];
     String lab=mode.equals("arabic")?o[1]:meaningOf(o);
     addOpt(opts,ids,lab,"p_"+o[1]);}
    shuffleOpts(opts,ids,rnd);
    String prompt=mode.equals("arabic")?meaningOf(ph):ph[1];
    String sub=mode.equals("meaning")?ph[2]:
      mode.equals("arabic")?L("Choose the Arabic","আরবিটি বেছে নিন"):
      L("Which meaning do you hear?","তুমি কী শুনতে পেয়েছো?");
    quizQ.add(new String[]{prompt,sub,ph[1],correct,
      opts.get(0),opts.get(1),opts.get(2),opts.get(3),meaningOf(ph),"p_"+ph[1],
      ids.get(0),ids.get(1),ids.get(2),ids.get(3),ph[1],ph[2],meaningOf(ph)});}
  }
  listenQ=0;listenScore=0;quizCorrect=0;quizStart=System.currentTimeMillis();
  show("listening");}
 String quizTitle(){
  switch(quizMode){
   case "meaning":return L("Meaning Quiz","অর্থের কুইজ");
   case "arabic":return L("Arabic Quiz","আরবি কুইজ");
   case "numbers":return L("Numbers Quiz","সংখ্যার কুইজ");
   case "alphabet":return L("Alphabet Quiz","বর্ণের কুইজ");
   case "vocab":return L("Words Quiz","শব্দের কুইজ");
   default:return L("Listening Quiz","শোনার কুইজ");}}
 void listening(){
  // ONE PAGE, no scroll: compact header + thin progress + compact question
  // card + 4 options + check button all fit phone height above the nav.
  if(quizQ.isEmpty()){startQuiz(quizMode);return;}
  int total=quizQ.size();
  header(quizTitle(),L("Question","প্রশ্ন")+" "+(listenQ+1)+" / "+total,true);
  add(bar(listenQ,total,TEAL2));gap(10);
  String[] cur=quizQ.get(Math.min(listenQ,total-1));
  LinearLayout hero=col();hero.setBackground(grad(DEEP,TEAL,22));hero.setPadding(dp(16),dp(12),dp(16),dp(12));
  hero.setGravity(Gravity.CENTER_HORIZONTAL);
  if(quizMode.equals("listening")){
   WaveView wave=new WaveView(this);hero.addView(wave,new LinearLayout.LayoutParams(-1,dp(28)));
   gapIn(hero,6);
   View big=iconCircle("speaker",TEAL,Color.WHITE,64);
   LinearLayout br=row();br.setGravity(Gravity.CENTER);br.addView(big);hero.addView(br);
   big.setOnClickListener(v->speak(cur[2])); // replay only by sound icon
  } else {
   TextView prompt=tv(cur[0],quizMode.equals("alphabet")?48:27,Color.WHITE,true);
   prompt.setGravity(Gravity.CENTER);
   prompt.setOnClickListener(v->speak(cur[2])); // tap Arabic -> speak aloud
   hero.addView(prompt);
   LinearLayout lr=row();lr.setGravity(Gravity.CENTER);
   lr.addView(speakerBtn(cur[2]));hero.addView(lr);
  }
  gapIn(hero,6);
  TextView q=tv(cur[1],15,0xFFBFE8DF,false);q.setGravity(Gravity.CENTER);hero.addView(q);
  add(hero);gap(10);
  add(tv(L("Choose the correct answer","সঠিক উত্তরটি বেছে নিন"),16,ink(),true));gap(6);
  String[] letters={"A","B","C","D"};
  final String[] chosen={null}; final String[] chosenId={null};
  List<LinearLayout> optViews=new ArrayList<>();
  for(int i=0;i<4;i++){
   String lab=cur[4+i]; String optId=cur.length>10+i?cur[10+i]:"";
   LinearLayout c=cardBox(card(),16);c.setPadding(dp(12),dp(8),dp(12),dp(8));
   LinearLayout r=row();
   TextView lt=tv(letters[i],15,TEAL,true);lt.setGravity(Gravity.CENTER);
   lt.setBackground(round(dark()?0xFF1B4A4E:LIGHT,22));lt.setPadding(dp(12),dp(7),dp(12),dp(7));
   r.addView(lt);LinearLayout tc=col();tc.setPadding(dp(12),0,0,0);
   TextView ot=tv(lab,quizMode.equals("arabic")?19:15,ink(),true);
   if(quizMode.equals("arabic"))ot.setGravity(Gravity.RIGHT);
   tc.addView(ot);
   r.addView(tc,new LinearLayout.LayoutParams(0,-2,1));
   c.addView(r);optViews.add(c);
   c.setOnClickListener(v->{chosen[0]=lab;chosenId[0]=optId;
     for(LinearLayout ov:optViews)ov.setBackground(round(card(),16));
     c.setBackground(round(dark()?0xFF17514D:0xFFDFF6F0,16));});
   add(c);gap(6);}
  Button check=pillBtn(L("Check Answer","উত্তর যাচাই করুন")+"  →",YELLOW2,DEEP);
  check.setOnClickListener(v->{
   if(chosen[0]==null){toast(L("Choose one answer","একটি উত্তর বেছে নিন"));return;}
   boolean ok=(chosenId[0]!=null&&chosenId[0].equals(cur[9]))
     ||Library.normLabel(chosen[0]).equals(Library.normLabel(cur[3]));
   quizResults.add(ok);quizChosen.add(chosen[0]);
   if(ok){quizCorrect++;listenScore+=100;markLearned(cur[9]);}
   listenQ++;listenTotal++;
   p.edit().putInt("quiz_q",p.getInt("quiz_q",0)+1)
     .putInt("quiz_ok",p.getInt("quiz_ok",0)+(ok?1:0)).apply();touchDay();bumpToday();
   if(listenQ>=total)show("quizresult");else show("listening");});
  add(check);
  // Auto voice aloud exactly 1 time per question (incl. first); replay = sound icon.
  speakAutoOnce(cur[2],quizSession*1000+listenQ);
 }
 int quizDetailIdx=0;
 void quizDetail(){
  if(quizQ.isEmpty()||quizDetailIdx>=quizQ.size()){show("quizresult");return;}
  String[] it=quizQ.get(quizDetailIdx);
  boolean ok=quizDetailIdx<quizResults.size()&&quizResults.get(quizDetailIdx);
  String chosen=quizDetailIdx<quizChosen.size()?quizChosen.get(quizDetailIdx):"";
  header(L("Question Details","প্রশ্নের বিস্তারিত"),
    L("Question","প্রশ্ন")+" "+(quizDetailIdx+1)+" / "+quizQ.size(),true);
  LinearLayout hero=col();hero.setBackground(grad(DEEP,TEAL,24));
  hero.setPadding(dp(18),dp(18),dp(18),dp(18));hero.setGravity(Gravity.CENTER_HORIZONTAL);
  String arabic=it.length>14?it[14]:it[2];
  TextView ar=tv(arabic,40,Color.WHITE,true);ar.setGravity(Gravity.CENTER);
  ar.setOnClickListener(v->speak(it[2]));hero.addView(ar);
  LinearLayout sr=row();sr.setGravity(Gravity.CENTER);sr.addView(speakerBtn(it[2]));hero.addView(sr);
  if(it.length>15){TextView tr=tv(it[15],22,Color.WHITE,true);tr.setGravity(Gravity.CENTER);hero.addView(tr);}
  if(it.length>16){TextView mn=tv(it[16],18,YELLOW2,true);mn.setGravity(Gravity.CENTER);hero.addView(mn);}
  add(hero);gap(14);
  sectionTitle(L("All Options","সব অপশন"),null);
  String[] letters={"A","B","C","D"};
  for(int i=0;i<4;i++){
   String lab=it[4+i];
   boolean isCorrect=Library.normLabel(lab).equals(Library.normLabel(it[3]));
   boolean isChosen=Library.normLabel(lab).equals(Library.normLabel(chosen));
   int bg=isCorrect?(dark()?0xFF17514D:0xFFDFF6F0):
          isChosen?(dark()?0xFF4A2A2E:0xFFFFE9EC):card();
   LinearLayout c=cardBox(bg,16);c.setPadding(dp(12),dp(10),dp(12),dp(10));
   LinearLayout r=row();
   TextView lt=tv(letters[i],15,TEAL,true);lt.setGravity(Gravity.CENTER);
   lt.setBackground(round(dark()?0xFF1B4A4E:LIGHT,22));lt.setPadding(dp(12),dp(7),dp(12),dp(7));
   r.addView(lt);
   TextView ot=tv(lab,quizMode.equals("arabic")?19:15,ink(),true);
   ot.setPadding(dp(12),0,0,0);r.addView(ot,new LinearLayout.LayoutParams(0,-2,1));
   if(isCorrect&&isChosen)r.addView(tv("✓ "+L("Your answer • Correct","তোমার উত্তর • সঠিক"),13,TEAL,true));
   else if(isCorrect)r.addView(tv("✓ "+L("Correct answer","সঠিক উত্তর"),13,TEAL,true));
   else if(isChosen)r.addView(tv("✕ "+L("Your answer","তোমার উত্তর"),13,0xFFD6455B,true));
   c.addView(r);
   c.setOnClickListener(v->speak(quizMode.equals("arabic")?lab:it[2]));
   add(c);gap(8);}
  Button back=pillBtn(L("Back to Result","ফলাফলে ফিরে যাও"),YELLOW2,DEEP);
  back.setOnClickListener(v->show("quizresult"));add(back);gap(12);
  tip("Green is correct. Red is your chosen answer.","সবুজ সঠিক। লাল তোমার বেছে নেওয়া উত্তর।");}
 void quizResult(){
  header(L("Quiz Result","কুইজের ফলাফল"),L("Your result","তোমার ফলাফল"),true);
  long secs=(System.currentTimeMillis()-quizStart)/1000;
  LinearLayout hero=col();hero.setBackground(grad(DEEP,TEAL,24));hero.setPadding(dp(18),dp(20),dp(18),dp(20));
  hero.setGravity(Gravity.CENTER_HORIZONTAL);
  LinearLayout stars=row();stars.setGravity(Gravity.CENTER);
  stars.addView(new IconView(this,"star",YELLOW2),new LinearLayout.LayoutParams(dp(30),dp(30)));
  stars.addView(iconCircle("trophy",Color.WHITE,TEAL2,54));
  stars.addView(new IconView(this,"star",YELLOW2),new LinearLayout.LayoutParams(dp(30),dp(30)));
  hero.addView(stars);
  TextView great=tv(quizCorrect>=8?L("Great Job!","তুমি দারুণ করেছো!"):
    quizCorrect>=5?L("Good Try!","ভালো চেষ্টা!"):L("Keep Practicing!","অনুশীলন চালিয়ে যাও!"),
    28,Color.WHITE,true);great.setGravity(Gravity.CENTER);hero.addView(great);
  TextView ar=tv(bn()?"তুমি দারুণ করেছো!":"Well done!",16,0xFFBFE8DF,false);ar.setGravity(Gravity.CENTER);hero.addView(ar);
  gapIn(hero,12);
  TextView score=tv(L("Your Score","তোমার স্কোর")+"  "+(quizCorrect*100)+" / "+(quizQ.size()*100)+"   •   "+quizCorrect+" / "+quizQ.size()+" "+L("Correct","সঠিক"),
    18,YELLOW2,true);score.setGravity(Gravity.CENTER);hero.addView(score);
  gapIn(hero,8);hero.addView(bar(quizCorrect,Math.max(quizQ.size(),1),YELLOW2));
  hero.addView(tv((quizQ.isEmpty()?0:quizCorrect*100/quizQ.size())+"% "+L("Accuracy","সঠিকতা"),13,0xFFBFE8DF,false));
  add(hero);gap(14);
  LinearLayout sr=row();
  sr.addView(statCard("✓ "+quizCorrect,L("Correct","সঠিক")),new LinearLayout.LayoutParams(0,-2,1));
  View s1=new View(this);s1.setLayoutParams(new LinearLayout.LayoutParams(dp(8),1));sr.addView(s1);
  sr.addView(statCard("✕ "+(quizQ.size()-quizCorrect),L("Wrong","ভুল")),new LinearLayout.LayoutParams(0,-2,1));
  View s2=new View(this);s2.setLayoutParams(new LinearLayout.LayoutParams(dp(8),1));sr.addView(s2);
  sr.addView(statCard((secs/60)+":"+String.format(Locale.US,"%02d",secs%60),L("Time Taken","সময় লেগেছে")),
    new LinearLayout.LayoutParams(0,-2,1));
  add(sr);gap(16);
  sectionTitle(L("Review Answers","উত্তরগুলো দেখে নাও"),null);
  for(int i=0;i<quizQ.size();i++){
   String[] it=quizQ.get(i);boolean ok=i<quizResults.size()&&quizResults.get(i);
   LinearLayout c=cardBox(ok?(dark()?0xFF17514D:0xFFDFF6F0):(dark()?0xFF4A2A2E:0xFFFFE9EC),18);
   LinearLayout r=row();
   r.addView(tv(String.valueOf(i+1),16,TEAL,true));
   LinearLayout tc=col();tc.setPadding(dp(12),0,0,0);
   tc.addView(tv(it[8],15,ink(),true));
   String chosenTxt=i<quizChosen.size()?quizChosen.get(i):"";
   tc.addView(tv(L("Your answer: ","তোমার উত্তর: ")+chosenTxt,12,ok?TEAL:0xFFD6455B,false));
   if(!ok)tc.addView(tv(L("Correct answer: ","সঠিক উত্তর: ")+it[3],12,muted(),false));
   r.addView(tc,new LinearLayout.LayoutParams(0,-2,1));
   r.addView(tv(ok?"✓ "+L("Correct","সঠিক"):"✕ "+L("Wrong","ভুল"),13,ok?TEAL:0xFFD6455B,true));
   r.addView(speakerBtn(it[2]));c.addView(r);
   final int qi=i;c.setOnClickListener(v->{quizDetailIdx=qi;prevScreen="quizresult";show("quizdetail");});
   add(c);gap(8);}
  LinearLayout br=row();
  Button again=pillBtn(L("Try Again","আবার চেষ্টা করো"),card(),TEAL);
  again.setOnClickListener(v->startQuiz(quizMode));br.addView(again);
  View s3=new View(this);s3.setLayoutParams(new LinearLayout.LayoutParams(dp(10),1));br.addView(s3);
  Button home=pillBtn(L("Back to Home","হোমে ফিরে যাও")+"  →",YELLOW2,DEEP);
  home.setOnClickListener(v->show("home"));br.addView(home,new LinearLayout.LayoutParams(0,-2,1));
  add(br);gap(12);
  tip("Practice makes progress.","অনুশীলনেই অগ্রগতি হয়!");}
 LinearLayout statCard(String big,String label){
  LinearLayout c=cardBox(card(),18);c.setGravity(Gravity.CENTER_HORIZONTAL);
  TextView b=tv(big,20,ink(),true);b.setGravity(Gravity.CENTER);c.addView(b);
  TextView l=tv(label,12,muted(),false);l.setGravity(Gravity.CENTER);c.addView(l);return c;}
 // ---- PROGRESS ----
 void progress(){
  header(L("Progress","আমার অগ্রগতি"),L("My progress","আমার অগ্রগতি"),false);
  LinearLayout hero=col();hero.setBackground(grad(DEEP,TEAL,24));hero.setPadding(dp(18),dp(18),dp(18),dp(18));
  LinearLayout hfr=row();
  hfr.addView(new IconView(this,"flame",0xFFFFC93D),new LinearLayout.LayoutParams(dp(30),dp(30)));
  hfr.addView(tv(" "+streak()+" "+L("Day Streak!","দিনের ধারা!"),24,Color.WHITE,true));
  hero.addView(hfr);
  hero.addView(tv(L("Keep it up!","চালিয়ে যাও!"),14,0xFFBFE8DF,false));
  gapIn(hero,10);
  LinearLayout week=row();
  String[] dn={"Sat","Sun","Mon","Tue","Wed","Thu","Fri"};
  Set<String> days=p.getStringSet("days",new HashSet<>());
  Calendar cal=Calendar.getInstance();
  for(int i=6;i>=0;i--){Calendar c=(Calendar)cal.clone();c.add(Calendar.DAY_OF_YEAR,-i);
   String d=new SimpleDateFormat("yyyy-MM-dd",Locale.US).format(c.getTime());
   String dayName=bn()?new String[]{"রবি","সোম","মঙ্গল","বুধ","বৃহঃ","শুক্র","শনি"}[c.get(Calendar.DAY_OF_WEEK)-1]
     :new SimpleDateFormat("EEE",Locale.US).format(c.getTime());
   TextView t=tv((days.contains(d)?"✓":"·")+"\n"+dayName,12,days.contains(d)?DEEP:Color.WHITE,true);
   t.setGravity(Gravity.CENTER);
   t.setBackground(round(days.contains(d)?0xFFD9F45C:0x33FFFFFF,24));
   t.setPadding(dp(8),dp(8),dp(8),dp(8));
   LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-2,1);lp.rightMargin=dp(6);
   week.addView(t,lp);}
  hero.addView(week);add(hero);gap(14);
  int lessons=learned().size();
  int qq=p.getInt("quiz_q",0),qok=p.getInt("quiz_ok",0);
  int acc=qq==0?0:qok*100/qq;
  LinearLayout sr=row();
  sr.addView(statCard(String.valueOf(xp()),L("Total XP","মোট পয়েন্ট")),new LinearLayout.LayoutParams(0,-2,1));
  View s1=new View(this);s1.setLayoutParams(new LinearLayout.LayoutParams(dp(8),1));sr.addView(s1);
  sr.addView(statCard(String.valueOf(lessons),L("Items Learned","শেখা আইটেম")),new LinearLayout.LayoutParams(0,-2,1));
  View s2=new View(this);s2.setLayoutParams(new LinearLayout.LayoutParams(dp(8),1));sr.addView(s2);
  sr.addView(statCard(acc+"%",L("Quiz Accuracy","কুইজ সঠিকতা")),new LinearLayout.LayoutParams(0,-2,1));
  add(sr);gap(16);
  sectionTitle(L("Your Skills","তোমার দক্ষতা"),null);
  skillRow("phones",L("Listening","শোনা"),qq==0?0:Math.min(100,acc));
  skillRow("chat",L("Phrases","বাক্যাংশ"),pctLearned("p_",Data.PHRASES,1));
  skillRow("book",L("Vocabulary","শব্দভাণ্ডার"),pctLearned("v_",Data.VOCAB,1));
  skillRow("book",L("Alphabet","বর্ণমালা"),pctLearned("a_",Data.ALPHABET,0));
  skillRow("mic",L("Speaking","বলা"),Math.min(100,p.getInt("speak_tries",0)*10));
  gap(6);
  sectionTitle(L("Achievements","অর্জনসমূহ"),null);
  LinearLayout ar=row();
  ar.addView(achieve("trophy",L("First Quiz","প্রথম কুইজ"),qq>0),new LinearLayout.LayoutParams(0,-2,1));
  View a1=new View(this);a1.setLayoutParams(new LinearLayout.LayoutParams(dp(8),1));ar.addView(a1);
  ar.addView(achieve("flame",L("7-Day Streak","৭ দিনের ধারা"),streak()>=7),new LinearLayout.LayoutParams(0,-2,1));
  View a2=new View(this);a2.setLayoutParams(new LinearLayout.LayoutParams(dp(8),1));ar.addView(a2);
  ar.addView(achieve("target",L("100 Items","১০০ আইটেম"),lessons>=100),new LinearLayout.LayoutParams(0,-2,1));
  add(ar);gap(12);
  tip("You're doing great!","তুমি দারুণ করছো!");}
 int pctLearned(String prefix,String[][] data,int colIdx){
  int done=0;for(String[] r:data)if(learned().contains(prefix+r[colIdx]))done++;
  return data.length==0?0:done*100/data.length;}
 void skillRow(String icon,String label,int pct){
  LinearLayout c=cardBox(card(),16);LinearLayout r=row();
  r.addView(iconCircle(icon,TEAL,dark()?0xFF1B4A4E:LIGHT,34));
  TextView lt=tv("  "+label,15,ink(),true);
  r.addView(lt,new LinearLayout.LayoutParams(0,-2,1));
  r.addView(tv(pct+"%",14,TEAL,true));c.addView(r);gapIn(c,6);
  c.addView(bar(pct,100,TEAL2));add(c);gap(8);}
 LinearLayout achieve(String icon,String label,boolean unlocked){
  LinearLayout c=cardBox(unlocked?(dark()?0xFF17514D:0xFFFFF6D8):card(),18);
  c.setGravity(Gravity.CENTER_HORIZONTAL);
  LinearLayout icr=row();icr.setGravity(Gravity.CENTER);
  icr.addView(iconCircle(unlocked?icon:"lock",unlocked?0xFFF2994A:muted(),
    dark()?0xFF1B4A4E:LIGHT,44));c.addView(icr);
  TextView l=tv(label,12,ink(),true);l.setGravity(Gravity.CENTER);c.addView(l);return c;}
 // ---- PROFILE / SETTINGS ----
 void profile(){
  header(L("Profile","আমার প্রোফাইল"),L("My profile","আমার প্রোফাইল"),false);
  String name=displayName();
  LinearLayout hero=col();hero.setBackground(grad(DEEP,TEAL,24));hero.setPadding(dp(16),dp(14),dp(16),dp(14));
  LinearLayout r=row();
  r.addView(iconCircle("user",TEAL,0xFFDFF6F0,64));
  LinearLayout tc=col();tc.setPadding(dp(14),0,0,0);
  tc.addView(tv(name,22,Color.WHITE,true));
  tc.addView(tv(L("Level ","লেভেল ")+level()+" • "+L("Beginner","শিক্ষানবিশ"),13,YELLOW2,true));
  r.addView(tc,new LinearLayout.LayoutParams(0,-2,1));
  Button edit=pillBtn(L("Edit","সম্পাদনা"),YELLOW2,DEEP);
  edit.setOnClickListener(v->editProfile());r.addView(edit);
  hero.addView(r);gapIn(hero,14);
  LinearLayout sr=row();
  sr.addView(heroStat(String.valueOf(streak()),L("Day Streak","দিনের ধারা")),new LinearLayout.LayoutParams(0,-2,1));
  sr.addView(heroStat(String.valueOf(xp()),L("Total XP","মোট পয়েন্ট")),new LinearLayout.LayoutParams(0,-2,1));
  sr.addView(heroStat(String.valueOf(learned().size()),L("Items Learned","শেখা আইটেম")),new LinearLayout.LayoutParams(0,-2,1));
  hero.addView(sr);add(hero);gap(14);
  sectionTitle(L("My Learning","আমার শেখা"),null);
  menuRow("target",L("Daily Goal","দৈনিক লক্ষ্য"),p.getInt("goal",10)+" "+L("items","আইটেম"),v->goalDialog());
  menuRow("bookmark",L("Saved Words","সংরক্ষিত শব্দ"),String.valueOf(saved().size()),v->savedDialog());
  menuRow("bell",L("Reminders","রিমাইন্ডার"),p.getBoolean("reminder",false)?"9:00 AM":L("Off","বন্ধ"),v->show("settings"));
  gap(8);sectionTitle(L("Language & Settings","ভাষা ও সেটিংস"),null);
  menuRow("globe",L("Learning Language","শেখার ভাষা"),L("Arabic to Bengali","আরবি থেকে বাংলা"),null);
  menuRow("book",L("Library Update","লাইব্রেরি আপডেট"),librarySummary(),v->manualLibraryCheck());
  menuRow("gear",L("Settings","সেটিংস"),"",v->show("settings"));
  gap(10);
  tip("Keep learning!","শিখতে থাকো, "+name+"!");}
 LinearLayout heroStat(String big,String label){
  LinearLayout c=col();c.setGravity(Gravity.CENTER_HORIZONTAL);
  TextView b=tv(big,19,Color.WHITE,true);b.setGravity(Gravity.CENTER);c.addView(b);
  TextView l=tv(label,11,0xFFBFE8DF,false);l.setGravity(Gravity.CENTER);c.addView(l);return c;}
 void menuRow(String icon,String title,String value,View.OnClickListener go){
  LinearLayout c=cardBox(card(),18);LinearLayout r=row();
  r.addView(iconCircle(icon,TEAL,dark()?0xFF1B4A4E:LIGHT,40));
  LinearLayout tc=col();tc.setPadding(dp(12),0,0,0);
  tc.addView(tv(title,15,ink(),true));
  r.addView(tc,new LinearLayout.LayoutParams(0,-2,1));
  if(value!=null&&!value.isEmpty())r.addView(chip(value,dark()?0xFF1B4A4E:0xFFE8F4F8,TEAL));
  r.addView(tv("  ›",20,muted(),true));c.addView(r);
  if(go!=null)c.setOnClickListener(go);
  add(c);gap(8);}
 void editProfile(){
  EditText et=new EditText(this);et.setText(p.getString("name","Guest Learner"));
  et.setHint(L("Your name","তোমার নাম"));
  new AlertDialog.Builder(this).setTitle(L("Edit Profile","প্রোফাইল সম্পাদনা")).setView(et)
   .setPositiveButton(L("Save","সংরক্ষণ"),(d,w)->{
     String n=et.getText().toString().trim();
     if(!n.isEmpty())p.edit().putString("name",n).apply();show("profile");})
   .setNegativeButton(L("Cancel","বাতিল"),null).show();}
 void savedDialog(){
  Set<String> s=saved();
  if(s.isEmpty()){toast(L("No saved words yet.","এখনো সংরক্ষিত শব্দ নেই।"));return;}
  StringBuilder b=new StringBuilder();
  for(String[] v:Data.VOCAB)if(s.contains("v_"+v[1]))b.append(v[1]).append("  ").append(v[2]).append(" • ").append(bn()?v[3]:v[4]).append("\n");
  for(String[] ph:Data.PHRASES)if(s.contains("p_"+ph[1]))b.append(ph[1]).append("  ").append(ph[2]).append(" • ").append(meaningOf(ph)).append("\n");
  new AlertDialog.Builder(this).setTitle(L("Saved Words","সংরক্ষিত শব্দ"))
   .setMessage(b.toString()).setPositiveButton(L("OK","ঠিক আছে"),null).show();}
 void settings(){
  header(L("Settings","সেটিংস"),L("App settings","অ্যাপ সেটিংস"),true);
  // One language at a time: tap toggles Bengali <-> English for the WHOLE app
  // immediately (show() rebuilds screen + nav) and persists the choice.
  menuRow("globe",L("App Language","অ্যাপের ভাষা"),bn()?"বাংলা":"English",v->{
    p.edit().putString("applang",bn()?"en":"bn").putBoolean("lang_migrated_v111",true).apply();
    show("settings");});
  switchRow("speaker",L("Audio & Voice","অডিও ও ভয়েস"),p.getBoolean("audio",true),v->{
    p.edit().putBoolean("audio",!p.getBoolean("audio",true)).apply();show("settings");});
  menuRow("chart",L("Learning Speed","শেখার গতি"),
    p.getFloat("rate",0.85f)<0.75f?L("Slow","ধীর"):p.getFloat("rate",0.85f)>0.95f?L("Fast","দ্রুত"):L("Normal","সাধারণ"),
    v->speedDialog());
  switchRow("play",L("Auto Play Audio","অটো অডিও"),p.getBoolean("autoplay",false),v->{
    p.edit().putBoolean("autoplay",!p.getBoolean("autoplay",false)).apply();show("settings");});
  switchRow("bell",L("Daily Reminder 9:00 AM","দৈনিক রিমাইন্ডার সকাল ৯টা"),p.getBoolean("reminder",false),
    v->toggleReminder());
  switchRow("moon",L("Dark Mode","ডার্ক মোড"),dark(),v->{
    p.edit().putBoolean("dark",!dark()).apply();show("settings");});
  menuRow("book",L("Library Update","লাইব্রেরি আপডেট"),librarySummary(),v->manualLibraryCheck());
  menuRow("shield",L("Privacy","গোপনীয়তা"),"",v->new AlertDialog.Builder(this)
    .setTitle(L("Privacy","গোপনীয়তা"))
    .setMessage(L("Nukta works offline. Internet is used only to check for new words/phrases (library update). No ads, no account, no tracking. Progress stays on this phone. Mic is used only for speaking practice.",
      "Nukta অফলাইনে চলে। ইন্টারনেট শুধু নতুন শব্দ/বাক্য (লাইব্রেরি আপডেট) খুঁজতে। বিজ্ঞাপন নেই, অ্যাকাউন্ট নেই, ট্র্যাকিং নেই। অগ্রগতি এই ফোনেই থাকে। মাইক শুধু বলার অনুশীলনে।"))
    .setPositiveButton(L("OK","ঠিক আছে"),null).show());
  menuRow("info",L("About Nukta","Nukta সম্পর্কে"),"v1.0.0",v->{
   LinearLayout ac=col();ac.setPadding(dp(20),dp(14),dp(20),dp(6));
   ImageView logoImg=new ImageView(this);
   logoImg.setImageResource(getResources().getIdentifier("logo_full","drawable",getPackageName()));
   logoImg.setAdjustViewBounds(true);
   ac.addView(logoImg,new LinearLayout.LayoutParams(dp(220),dp(220)));
   ac.addView(tv(L("Daily Arabic speaking for Bengali speakers in Saudi Arabia.\n\nSpeaking check: Whisper Tiny inside the app (whisper.cpp, MIT), fully offline.\n\nLibrary: github.com/mrbrown-mi/Nukta-LearnArabic\n\nBuilt with Muse",
     "সৌদি আরবে বাংলা ভাষীদের জন্য দৈনন্দিন আরবি বলা শেখা।\n\nবলার যাচাই: অ্যাপের ভিতরে Whisper Tiny (whisper.cpp, MIT), সম্পূর্ণ অফলাইন।\n\nলাইব্রেরি: github.com/mrbrown-mi/Nukta-LearnArabic\n\nBuilt with Muse"),14,ink(),false));
   new AlertDialog.Builder(this)
    .setTitle(L("Nukta - Learn Arabic Easily","Nukta - সহজে আরবি শিক্ষা"))
    .setView(ac)
    .setPositiveButton(L("OK","ঠিক আছে"),null).show();});
  gap(6);
  TextView made=tv(L("Made for learners","শিক্ষার্থীদের জন্য তৈরি"),13,muted(),false);
  made.setGravity(Gravity.CENTER);add(made);}
 void switchRow(String icon,String title,boolean on,View.OnClickListener go){
  LinearLayout c=cardBox(card(),18);LinearLayout r=row();
  r.addView(iconCircle(icon,TEAL,dark()?0xFF1B4A4E:LIGHT,40));
  r.addView(tv("  "+title,15,ink(),true),new LinearLayout.LayoutParams(0,-2,1));
  Switch sw=new Switch(this);sw.setChecked(on);sw.setOnClickListener(go);r.addView(sw);
  c.addView(r);c.setOnClickListener(go);add(c);gap(8);}
 void speedDialog(){
  String[] opts={L("Slow","ধীর"),L("Normal","সাধারণ"),L("Fast","দ্রুত")};
  float[] rates={0.65f,0.85f,1.05f};
  new AlertDialog.Builder(this).setTitle(L("Learning Speed","শেখার গতি"))
   .setItems(opts,(d,w)->{p.edit().putFloat("rate",rates[w]).apply();applyTtsRate();
     show("settings");}).show();}
 void toggleReminder(){
  boolean on=!p.getBoolean("reminder",false);
  if(on&&Build.VERSION.SDK_INT>=33&&
     checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED){
   requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},9);}
  p.edit().putBoolean("reminder",on).apply();
  AlarmManager am=(AlarmManager)getSystemService(ALARM_SERVICE);
  Intent i=new Intent(this,ReminderReceiver.class);
  PendingIntent pi=PendingIntent.getBroadcast(this,1,i,
    PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
  if(on){Calendar c=Calendar.getInstance();c.set(Calendar.HOUR_OF_DAY,9);
   c.set(Calendar.MINUTE,0);c.set(Calendar.SECOND,0);
   if(c.getTimeInMillis()<System.currentTimeMillis())c.add(Calendar.DAY_OF_YEAR,1);
   am.setRepeating(AlarmManager.RTC_WAKEUP,c.getTimeInMillis(),AlarmManager.INTERVAL_DAY,pi);
   toast(L("Reminder on: 9:00 AM daily","রিমাইন্ডার চালু: প্রতিদিন সকাল ৯টা"));}
  else{am.cancel(pi);toast(L("Reminder off","রিমাইন্ডার বন্ধ"));}
  show("settings");}
 // ---- NAV ----
 void buildNav(){
  navBar.removeAllViews();
  GradientDrawable nd=new GradientDrawable();nd.setColor(card());
  nd.setCornerRadii(new float[]{dp(26),dp(26),dp(26),dp(26),0,0,0,0});
  navBar.setBackground(nd);
  navItem("home",L("Home","হোম"),"home",()->show("home"));
  navItem("book",L("Phrases","বাক্য"),"phrases",()->show("phrases"));
  // center raised button (reference design)
  LinearLayout center=col();center.setGravity(Gravity.CENTER_HORIZONTAL);
  String centerIcon=screen.equals("speaking")?"mic":
    (screen.equals("listening")||screen.equals("quizresult")||screen.equals("quiz"))?"phones":"book";
  FrameLayout micF=new FrameLayout(this);micF.setBackground(grad(TEAL2,TEAL,27));
  micF.setElevation(dp(6));
  IconView micIc=new IconView(this,centerIcon,Color.WHITE);
  micIc.setPadding(dp(16),dp(14),dp(16),dp(14));
  micF.addView(micIc,new FrameLayout.LayoutParams(dp(58),dp(54)));
  center.addView(micF);
  TextView cl=tv(L("Speaking","বলুন"),11,tab.equals("speaking")?TEAL:muted(),true);
  cl.setGravity(Gravity.CENTER);center.addView(cl);
  center.setOnClickListener(v->show("speaking"));
  navBar.addView(center,new LinearLayout.LayoutParams(0,-2,1));
  navItem("chart",L("Progress","অগ্রগতি"),"progress",()->show("progress"));
  navItem("user",L("Profile","প্রোফাইল"),"profile",()->show("profile"));}
 void navItem(String icon,String label,String key,Runnable go){
  LinearLayout c=col();c.setGravity(Gravity.CENTER_HORIZONTAL);c.setPadding(0,dp(6),0,dp(2));
  boolean sel=tab.equals(key);
  LinearLayout icr=row();icr.setGravity(Gravity.CENTER);
  icr.addView(new IconView(this,icon,sel?TEAL:muted()),new LinearLayout.LayoutParams(dp(24),dp(24)));
  c.addView(icr);
  TextView l=tv(label,11,sel?TEAL:muted(),sel);l.setGravity(Gravity.CENTER);c.addView(l);
  if(sel){View dot=new View(this);dot.setBackground(round(TEAL,4));
   LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(dp(18),dp(4));lp.topMargin=dp(3);
   c.addView(dot,lp);}
  c.setOnClickListener(v->go.run());
  navBar.addView(c,new LinearLayout.LayoutParams(0,-2,1));}

 // ---- Clean outline icons (reference design; no emoji) ----
 class IconView extends View{
  final String name; final int color;
  IconView(Context c,String n,int col){super(c);name=n;color=col;}
  protected void onDraw(Canvas cv){
   // Draw inside padding box. Stroke width is in 24-unit icon space: canvas
   // scale applies it once. (v1.1.0 used 1.9*u before scaling, multiplying
   // stroke by u again -> thick filled blobs on device.)
   float cw=getWidth()-getPaddingLeft()-getPaddingRight();
   float ch=getHeight()-getPaddingTop()-getPaddingBottom();
   float u=Math.min(cw,ch)/24f;
   Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);p.setColor(color);
   p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(1.9f);
   p.setStrokeCap(Paint.Cap.ROUND);p.setStrokeJoin(Paint.Join.ROUND);
   Paint f=new Paint(Paint.ANTI_ALIAS_FLAG);f.setColor(color);f.setStyle(Paint.Style.FILL);
   cv.translate(getPaddingLeft()+(cw-24*u)/2,getPaddingTop()+(ch-24*u)/2);cv.scale(u,u);
   Path pt=new Path();
   switch(name){
    case "home": pt.moveTo(4,11);pt.lineTo(12,4);pt.lineTo(20,11);
     pt.moveTo(6.5f,9.5f);pt.lineTo(6.5f,20);pt.lineTo(17.5f,20);pt.lineTo(17.5f,9.5f);
     pt.moveTo(10,20);pt.lineTo(10,14.5f);pt.lineTo(14,14.5f);pt.lineTo(14,20);cv.drawPath(pt,p);break;
    case "book": pt.moveTo(12,6);pt.cubicTo(9,4,5.5f,4,4,4.5f);pt.lineTo(4,19);
     pt.cubicTo(5.5f,18.5f,9,18.5f,12,20);pt.cubicTo(15,18.5f,18.5f,18.5f,20,19);
     pt.lineTo(20,4.5f);pt.cubicTo(18.5f,4,15,4,12,6);pt.moveTo(12,6);pt.lineTo(12,20);
     cv.drawPath(pt,p);break;
    case "chart": pt.moveTo(5,20);pt.lineTo(5,12);pt.moveTo(12,20);pt.lineTo(12,5);
     pt.moveTo(19,20);pt.lineTo(19,9);cv.drawPath(pt,p);break;
    case "user": cv.drawCircle(12,8.5f,4,p);
     pt.moveTo(4.5f,20.5f);pt.cubicTo(6,16,9,14.5f,12,14.5f);
     pt.cubicTo(15,14.5f,18,16,19.5f,20.5f);cv.drawPath(pt,p);break;
    case "bell": pt.moveTo(6,16);pt.cubicTo(6,10,8,5,12,5);
     pt.cubicTo(16,5,18,10,18,16);pt.lineTo(19.5f,18.5f);pt.lineTo(4.5f,18.5f);
     pt.close();cv.drawPath(pt,p);cv.drawCircle(12,21,1.6f,f);break;
    case "speaker": pt.moveTo(4,9.5f);pt.lineTo(8,9.5f);pt.lineTo(14,5);
     pt.lineTo(14,19);pt.lineTo(8,14.5f);pt.lineTo(4,14.5f);pt.close();cv.drawPath(pt,p);
     pt.reset();pt.moveTo(16.5f,9);pt.cubicTo(18.5f,11,18.5f,13,16.5f,15);cv.drawPath(pt,p);break;
    case "mic": cv.drawRoundRect(new RectF(9,3,15,14),3,3,p);
     pt.moveTo(5.5f,11);pt.cubicTo(5.5f,16.5f,8.5f,19,12,19);
     pt.cubicTo(15.5f,19,18.5f,16.5f,18.5f,11);pt.moveTo(12,19);pt.lineTo(12,21.5f);
     cv.drawPath(pt,p);break;
    case "phones": pt.moveTo(4.5f,15);pt.lineTo(4.5f,13);
     pt.cubicTo(4.5f,7.5f,8,4.5f,12,4.5f);pt.cubicTo(16,4.5f,19.5f,7.5f,19.5f,13);
     pt.lineTo(19.5f,15);cv.drawPath(pt,p);
     cv.drawRoundRect(new RectF(3,13.5f,7,19.5f),2,2,p);
     cv.drawRoundRect(new RectF(17,13.5f,21,19.5f),2,2,p);break;
    case "chat": cv.drawRoundRect(new RectF(4,5,20,16),3.5f,3.5f,p);
     pt.moveTo(8,16);pt.lineTo(8,20.5f);pt.lineTo(13,16);cv.drawPath(pt,p);
     pt.reset();pt.moveTo(8,9.5f);pt.lineTo(16,9.5f);pt.moveTo(8,12.8f);pt.lineTo(13.5f,12.8f);
     cv.drawPath(pt,p);break;
    case "bulb": cv.drawCircle(12,10,6,p);
     pt.moveTo(9.5f,19);pt.lineTo(14.5f,19);pt.moveTo(10.5f,21.5f);pt.lineTo(13.5f,21.5f);
     cv.drawPath(pt,p);break;
    case "flame": pt.moveTo(12,3);pt.cubicTo(14,7,18,9.5f,18,14.5f);
     pt.cubicTo(18,18.5f,15.3f,21,12,21);pt.cubicTo(8.7f,21,6,18.5f,6,14.8f);
     pt.cubicTo(6,11.5f,8,9,9.5f,6.8f);pt.cubicTo(10,9,11,10,12,10.5f);
     pt.cubicTo(12,8,12,5.5f,12,3);cv.drawPath(pt,f);break;
    case "star": for(int i=0;i<10;i++){double a=-Math.PI/2+i*Math.PI/5;
      float rr=i%2==0?9f:4f;float x=12+(float)(rr*Math.cos(a)),y=12+(float)(rr*Math.sin(a));
      if(i==0)pt.moveTo(x,y);else pt.lineTo(x,y);}pt.close();cv.drawPath(pt,f);break;
    case "check": cv.drawCircle(12,12,9,p);
     pt.moveTo(8,12.5f);pt.lineTo(11,15.5f);pt.lineTo(16.5f,8.5f);cv.drawPath(pt,p);break;
    case "target": cv.drawCircle(12,12,9,p);cv.drawCircle(12,12,5,p);
     cv.drawCircle(12,12,1.8f,f);break;
    case "bookmark": pt.moveTo(7,4);pt.lineTo(17,4);pt.lineTo(17,20);
     pt.lineTo(12,16);pt.lineTo(7,20);pt.close();cv.drawPath(pt,p);break;
    case "globe": cv.drawCircle(12,12,9,p);
     pt.moveTo(3,12);pt.lineTo(21,12);
     pt.moveTo(12,3);pt.cubicTo(7,7,7,17,12,21);
     pt.moveTo(12,3);pt.cubicTo(17,7,17,17,12,21);cv.drawPath(pt,p);break;
    case "gear": cv.drawCircle(12,12,3.2f,p);
     for(int i=0;i<8;i++){double a=i*Math.PI/4;
      cv.drawLine(12+(float)(6.5*Math.cos(a)),12+(float)(6.5*Math.sin(a)),
        12+(float)(9*Math.cos(a)),12+(float)(9*Math.sin(a)),p);}break;
    case "moon": pt.moveTo(19,15.5f);pt.cubicTo(15,18,9,16.5f,6.8f,12.5f);
     pt.cubicTo(5,9,7,4.8f,10.5f,3.8f);pt.cubicTo(8.8f,7,9.5f,11,12.3f,13.8f);
     pt.cubicTo(14.3f,15.8f,16.8f,16.2f,19,15.5f);cv.drawPath(pt,p);break;
    case "shield": pt.moveTo(12,3.5f);pt.lineTo(19,6);pt.lineTo(19,12);
     pt.cubicTo(19,17,16,19.8f,12,21);pt.cubicTo(8,19.8f,5,17,5,12);
     pt.lineTo(5,6);pt.close();cv.drawPath(pt,p);
     pt.reset();pt.moveTo(9,12);pt.lineTo(11.2f,14.2f);pt.lineTo(15.5f,9.5f);cv.drawPath(pt,p);break;
    case "info": cv.drawCircle(12,12,9,p);cv.drawCircle(12,8,1.4f,f);
     pt.moveTo(12,11.5f);pt.lineTo(12,16.5f);cv.drawPath(pt,p);break;
    case "trophy": pt.moveTo(7,4);pt.lineTo(17,4);pt.lineTo(17,9);
     pt.cubicTo(17,13,14.8f,15,12,15);pt.cubicTo(9.2f,15,7,13,7,9);pt.close();
     cv.drawPath(pt,p);pt.reset();
     pt.moveTo(7,6);pt.cubicTo(4,6,4,11,7.5f,11.5f);
     pt.moveTo(17,6);pt.cubicTo(20,6,20,11,16.5f,11.5f);
     pt.moveTo(12,15);pt.lineTo(12,18.5f);pt.moveTo(8,20.5f);pt.lineTo(16,20.5f);
     cv.drawPath(pt,p);break;
    case "lock": cv.drawRoundRect(new RectF(5.5f,11,18.5f,20.5f),2.5f,2.5f,p);
     pt.moveTo(8.5f,11);pt.lineTo(8.5f,8);pt.cubicTo(8.5f,5,15.5f,5,15.5f,8);
     pt.lineTo(15.5f,11);cv.drawPath(pt,p);cv.drawCircle(12,15.8f,1.7f,f);break;
    case "again": pt.moveTo(19.5f,12);pt.cubicTo(19.5f,16.5f,16,20,12,20);
     pt.cubicTo(7.8f,20,4.5f,16.4f,4.5f,12);pt.cubicTo(4.5f,7.6f,7.8f,4,12,4);
     pt.cubicTo(15,4,17.6f,5.8f,18.8f,8.5f);cv.drawPath(pt,p);
     pt.reset();pt.moveTo(18.8f,4.5f);pt.lineTo(18.8f,9);pt.lineTo(14.3f,9);cv.drawPath(pt,p);break;
    case "play": pt.moveTo(8,5);pt.lineTo(19,12);pt.lineTo(8,19);pt.close();cv.drawPath(pt,f);break;
    default: cv.drawCircle(12,12,8,p);
   }}}
 class RingView extends View{
  final int pct; RingView(Context c,int p){super(c);pct=p;}
  protected void onDraw(Canvas cv){
   float w=getWidth(),h=getHeight();float sw=dp(7);
   RectF r=new RectF(sw/2+2,sw/2+2,w-sw/2-2,h-sw/2-2);
   Paint bg=new Paint(Paint.ANTI_ALIAS_FLAG);bg.setStyle(Paint.Style.STROKE);
   bg.setStrokeWidth(sw);bg.setColor(dark()?0xFF1B4A4E:0xFFE3EDEA);
   bg.setStrokeCap(Paint.Cap.ROUND);cv.drawArc(r,0,360,false,bg);
   Paint fg=new Paint(Paint.ANTI_ALIAS_FLAG);fg.setStyle(Paint.Style.STROKE);
   fg.setStrokeWidth(sw);fg.setColor(TEAL2);fg.setStrokeCap(Paint.Cap.ROUND);
   cv.drawArc(r,-90,Math.max(0,Math.min(100,pct))*3.6f,false,fg);
   if(pct>0){Paint y=new Paint(Paint.ANTI_ALIAS_FLAG);y.setStyle(Paint.Style.STROKE);
    y.setStrokeWidth(sw);y.setColor(YELLOW2);y.setStrokeCap(Paint.Cap.ROUND);
    cv.drawArc(r,200,36,false,y);}}}
 class WaveView extends View{
  WaveView(Context c){super(c);}
  protected void onDraw(Canvas cv){
   float w=getWidth(),h=getHeight();int n=28;float bw=w/n;
   int[] hs={3,6,10,7,14,20,12,24,16,28,18,10,22,30,14,26,12,20,9,16,24,11,18,7,13,6,9,4};
   for(int i=0;i<n;i++){Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
    p.setColor(i<n*0.55f?TEAL2:(i<n*0.8f?0xFF7BC96F:0xFFF2994A));
    float bh=h*hs[i]/32f;float x=i*bw+bw*0.28f;
    cv.drawRoundRect(new RectF(x,(h-bh)/2,x+bw*0.44f,(h+bh)/2),bw*0.22f,bw*0.22f,p);}}}
 @Override protected void onDestroy(){
  if(tts!=null){tts.stop();tts.shutdown();}
  if(player!=null)player.release();
  super.onDestroy();}
}
