package com.nukta.arabi;
import android.app.*;
import android.content.*;
import android.os.Build;
public class ReminderReceiver extends BroadcastReceiver{
 public void onReceive(Context c,Intent i){
  NotificationManager nm=(NotificationManager)c.getSystemService(Context.NOTIFICATION_SERVICE);
  if(Build.VERSION.SDK_INT>=26)
   nm.createNotificationChannel(new NotificationChannel("nukta","Nukta reminders",NotificationManager.IMPORTANCE_DEFAULT));
  Intent open=new Intent(c,MainActivity.class);
  PendingIntent pi=PendingIntent.getActivity(c,0,open,PendingIntent.FLAG_IMMUTABLE);
  Notification.Builder b=Build.VERSION.SDK_INT>=26?
   new Notification.Builder(c,"nukta"):new Notification.Builder(c);
  b.setSmallIcon(android.R.drawable.ic_dialog_info)
   .setContentTitle("Nukta - সহজে আরবি শিক্ষা")
   .setContentText("আজকের আরবি অনুশীলন করুন • Practice Arabic today")
   .setContentIntent(pi).setAutoCancel(true);
  nm.notify(1,b.build());}}
