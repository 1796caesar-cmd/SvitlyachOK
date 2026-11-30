package ua.svitlyachok.app;
import android.app.*;
import android.content.*;
import android.media.*;
import android.net.Uri;
import android.os.*;
import android.view.*;
import android.widget.*;
final class SoundSettings {
    static final int PICK=6900;private final MainActivity a;private MediaPlayer player;private int pending=-1;
    SoundSettings(MainActivity a){this.a=a;}
    void stop(){if(player!=null){try{player.release();}catch(Exception ignored){}player=null;}}
    String label(int type){String value=PushService.choice(a,type);if("modern".equals(value))return "Modern";if("system".equals(value))return "Системний звук";if("silent".equals(value))return "Без звуку";return "Власна мелодія";}
    void save(int type,String value){Store.prefs(a).edit().putString("sound_event_"+type,value).apply();PushService.channels(a);a.render();}
    void preview(int type){stop();Uri uri=PushService.soundUri(a,type,PushService.choice(a,type));if(uri==null){Toast.makeText(a,"Без звуку",Toast.LENGTH_SHORT).show();return;}try{player=new MediaPlayer();player.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build());player.setDataSource(a,uri);player.setOnCompletionListener(m->{if(player==m)stop();});player.setOnPreparedListener(m->{if(player==m)m.start();});player.setOnErrorListener((m,w,e)->{if(player==m)stop();Toast.makeText(a,"Не вдалося відтворити звук",Toast.LENGTH_SHORT).show();return true;});player.prepareAsync();}catch(Exception e){stop();Toast.makeText(a,"Не вдалося відтворити звук",Toast.LENGTH_SHORT).show();}}
    void choose(int type){new AlertDialog.Builder(a).setTitle(PushService.TITLES[type]).setItems(new String[]{"Modern","Системний звук","Власна мелодія","Без звуку"},(d,i)->{if(i==2){pending=type;Intent intent=new Intent(RingtoneManager.ACTION_RINGTONE_PICKER).putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE,RingtoneManager.TYPE_NOTIFICATION).putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT,false).putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT,false);try{a.startActivityForResult(intent,PICK);}catch(Exception e){pending=-1;Toast.makeText(a,"Системний вибір мелодії недоступний",Toast.LENGTH_SHORT).show();}}else save(type,i==0?"modern":i==1?"system":"silent");}).setNegativeButton("Скасувати",null).show();}
    void result(int request,int result,Intent data){if(request!=PICK)return;int type=pending;pending=-1;if(type<0||result!=Activity.RESULT_OK||data==null)return;Uri uri=data.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI);if(uri!=null)save(type,uri.toString());}
    void show(LinearLayout parent){a.add(parent,a.text("Звуки подій",18,a.YELLOW,true),12);for(int i=0;i<PushService.TITLES.length;i++){final int type=i;a.add(parent,a.text(PushService.TITLES[i],14,a.WHITE,true),9);LinearLayout row=a.horizontal();TextView select=a.button(label(type)+"  ▾",false,()->choose(type));row.addView(select,new LinearLayout.LayoutParams(0,-2,1));TextView play=a.button("▶",false,()->preview(type));play.setContentDescription("Прослухати: "+PushService.TITLES[i]);row.addView(play,new LinearLayout.LayoutParams(a.dp(52),-2));a.add(parent,row,3);}a.add(parent,a.text("Android може змінювати звук та гучність каналів. Власна мелодія залежить від системного вибору телефона.",12,a.MUTED,false),6);}
}
