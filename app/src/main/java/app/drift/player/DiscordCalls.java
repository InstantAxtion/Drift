package app.drift.player;

import android.app.Notification;
import android.os.Build;
import android.os.Process;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import java.util.*;
import java.util.regex.Pattern;

/**
 * Optional, system-bound notification listener. Only keep the current call
 * states in memory. Never inspect message text, invoke actions or change Discord.
 * Listener callbacks and alert playback run on the main thread.
 */
public final class DiscordCalls extends NotificationListenerService {
    enum Mic { NO_CALL, UNKNOWN, MUTED, OPEN }
    private static final Pattern VOICE_CHANNEL=Pattern.compile(
            "(?:^|[^a-z])(?:voice|voicechat|voip|calls?|ongoingcall)(?:[^a-z]|$)");
    private static DiscordCalls connected;
    private final Map<String,Mic> calls=new HashMap<>();
    private static final Set<Runnable> observers=new HashSet<>();

    static boolean connected(){return connected!=null;}
    static void observe(Runnable callback){observers.add(callback);}
    static void remove(Runnable callback){observers.remove(callback);}
    private static void changed(){
        for(Runnable callback:new ArrayList<>(observers))callback.run();
    }
    static Mic current(){
        if(connected==null||connected.calls.isEmpty())return Mic.NO_CALL;
        // A foreground service may post a second notice without controls.
        boolean muted=connected.calls.containsValue(Mic.MUTED);
        boolean open=connected.calls.containsValue(Mic.OPEN);
        if(open==muted)return Mic.UNKNOWN;
        return open?Mic.OPEN:Mic.MUTED;
    }
    private static boolean discord(StatusBarNotification notice){
        return notice!=null&&"com.discord".equals(notice.getPackageName())
                &&Process.myUserHandle().equals(notice.getUser());
    }

    static Mic classify(Notification note){
        if(note==null||(note.flags&Notification.FLAG_GROUP_SUMMARY)!=0
                ||Notification.CATEGORY_MESSAGE.equals(note.category)
                ||Notification.CATEGORY_MISSED_CALL.equals(note.category))return Mic.NO_CALL;
        boolean ongoing=(note.flags&(Notification.FLAG_ONGOING_EVENT|Notification.FLAG_FOREGROUND_SERVICE))!=0;
        boolean call=Notification.CATEGORY_CALL.equals(note.category);
        if(Build.VERSION.SDK_INT>=34&&note.extras!=null){
            int type=note.extras.getInt(Notification.EXTRA_CALL_TYPE);
            if(type==Notification.CallStyle.CALL_TYPE_INCOMING
                    ||type==Notification.CallStyle.CALL_TYPE_SCREENING)return Mic.NO_CALL;
            if(type==Notification.CallStyle.CALL_TYPE_ONGOING)ongoing=call=true;
        }
        if(!ongoing)return Mic.NO_CALL;
        String channel=note.getChannelId();
        if(channel!=null&&VOICE_CHANNEL.matcher(channel.toLowerCase(Locale.ROOT)).find())call=true;
        boolean mute=false,unmute=false;
        if(note.actions!=null)for(Notification.Action action:note.actions){
            if(action==null)continue;
            String label=action.title==null?"":action.title.toString().toLowerCase(Locale.ROOT)
                    .replaceAll("\\p{Cf}","").trim().replaceAll("\\s+"," ");
            switch(label){
                case "answer","accept","decline","reject","answer call","decline call" -> {return Mic.NO_CALL;}
                case "disconnect","hang up","end call","leave call","leave voice","leave voice channel",
                        "deafen","undeafen" -> call=true;
                case "mute","mute mic","mute microphone","mute myself","turn off microphone" -> mute=true;
                case "unmute","unmute mic","unmute microphone","unmute myself","turn on microphone" -> unmute=true;
            }
            if(Build.VERSION.SDK_INT>=28){
                int semantic=action.getSemanticAction();
                if(semantic==Notification.Action.SEMANTIC_ACTION_MUTE)mute=true;
                if(semantic==Notification.Action.SEMANTIC_ACTION_UNMUTE)unmute=true;
            }
        }
        if(!call)return Mic.NO_CALL;
        // The button describes what pressing it would do, not the current state.
        if(mute==unmute)return Mic.UNKNOWN;
        return unmute?Mic.MUTED:Mic.OPEN;
    }

    private void update(StatusBarNotification notice){
        Mic mic=classify(notice.getNotification());
        if(mic==Mic.NO_CALL)calls.remove(notice.getKey());
        else calls.put(notice.getKey(),mic);
    }
    @Override public void onListenerConnected(){
        calls.clear();
        // An update or process restart can happen in the middle of a call.
        try {
            StatusBarNotification[] active=getActiveNotifications();
            if(active!=null)for(var notice:active)if(discord(notice))update(notice);
        } catch(SecurityException unavailable){calls.clear();}
        connected=this;
        changed();
    }
    @Override public void onNotificationPosted(StatusBarNotification notice){
        if(connected!=this||!discord(notice))return;
        Mic before=current();
        update(notice);
        if(before!=current())changed();
    }
    @Override public void onNotificationRemoved(StatusBarNotification notice){
        if(connected!=this||!discord(notice))return;
        if(calls.remove(notice.getKey())!=null)changed();
    }
    @Override public void onListenerDisconnected(){
        calls.clear();
        if(connected==this){
            connected=null;
            changed();
        }
    }
    @Override public void onDestroy(){
        onListenerDisconnected();
        super.onDestroy();
    }
}
