package com.music.kitchordlegacy;

import android.app.Notification;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.media.AudioManager;
import android.os.IBinder;

/** Keeps music alive in the background and shows the notification controls. */
public class PlayerService extends Service {
    static final String TOGGLE = "kitchord.TOGGLE", NEXT = "kitchord.NEXT",
            PREV = "kitchord.PREV", STOP = "kitchord.STOP";
    private static final String STOP_SAVING = "kitchord.STOP_SAVING";
    private static PlayerService running;

    private final BroadcastReceiver unplugged = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { Player.get(c).pause(); }
    };

    static void start(Context c) { c.startService(new Intent(c, PlayerService.class)); }

    static void update(Context c) { if (running != null) running.show(); }

    @Override public void onCreate() {
        super.onCreate();
        running = this;
        registerReceiver(unplugged, new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY));
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        String a = intent == null ? null : intent.getAction();
        Player p = Player.get(this);
        if (TOGGLE.equals(a)) p.toggle();
        else if (NEXT.equals(a)) p.next();
        else if (PREV.equals(a)) p.previous();
        else if (STOP.equals(a)) p.stop();
        else if (STOP_SAVING.equals(a)) p.stopSaving();
        show();
        return START_NOT_STICKY;
    }

    private PendingIntent action(String a) {
        return PendingIntent.getService(this, 0, new Intent(this, PlayerService.class).setAction(a), 0);
    }

    @SuppressWarnings("deprecation")
    private void show() {
        Player p = Player.get(this);
        Track t = p.current();
        android.app.NotificationManager manager =
                (android.app.NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        String saving = p.saveText();
        Notification download = saving == null ? null : new Notification.Builder(this)
                .setSmallIcon(android.R.drawable.stat_sys_download)
                .setContentTitle("KitChord")
                .setContentText(saving)
                .setOngoing(true)
                .setWhen(0)
                .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Stop downloads", action(STOP_SAVING))
                .build();
        if (saving == null) manager.cancel(2);
        if (t == null || p.stopped) {
            // Also removes a paused notification that is no longer "foreground".
            manager.cancel(1);
            if (download != null) startForeground(2, download);
            else {
                stopForeground(true);
                stopSelf();
            }
            return;
        }
        if (download != null) manager.notify(2, download);
        PendingIntent open = PendingIntent.getActivity(this, 0,
                new Intent(this, MainActivity.class).setFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP), 0);
        Notification n = new Notification.Builder(this)
                .setSmallIcon(R.drawable.ic_note)
                .setContentTitle(t.title)
                .setContentText(t.artist)
                .setContentIntent(open)
                .setDeleteIntent(action(STOP))
                .setOngoing(p.isPlaying())
                .setPriority(Notification.PRIORITY_HIGH)
                .setWhen(0)
                .addAction(android.R.drawable.ic_media_previous, "Prev", action(PREV))
                .addAction(p.isPlaying() ? android.R.drawable.ic_media_pause : android.R.drawable.ic_media_play,
                        p.isPlaying() ? "Pause" : "Play", action(TOGGLE))
                .addAction(android.R.drawable.ic_media_next, "Next", action(NEXT))
                .build();
        if (p.isPlaying()) startForeground(1, n);
        else {
            // Paused: the notification can be swiped away.
            if (download != null) startForeground(2, download); // still busy: stay alive
            else stopForeground(false);
            manager.notify(1, n);
        }
    }

    @Override public void onTaskRemoved(Intent root) {
        if (!Player.get(this).isPlaying()) Player.get(this).stop();
    }

    @Override public void onDestroy() {
        running = null;
        unregisterReceiver(unplugged);
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent i) { return null; }
}
