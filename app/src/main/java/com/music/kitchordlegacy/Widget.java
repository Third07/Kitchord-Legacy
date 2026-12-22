package com.music.kitchordlegacy;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.widget.RemoteViews;

/** Home screen controls. */
public class Widget extends AppWidgetProvider {
    private static String shown = "";

    @Override public void onUpdate(Context c, AppWidgetManager manager, int[] ids) {
        manager.updateAppWidget(ids, views(c, Player.get(c)));
    }

    /** Redraws only when something visible changed. */
    static void refresh(Context c, Player p) {
        Track t = p.current();
        String now = (t == null ? "" : t.key()) + p.isPlaying();
        if (now.equals(shown)) return;
        shown = now;
        AppWidgetManager.getInstance(c).updateAppWidget(new ComponentName(c, Widget.class), views(c, p));
    }

    private static RemoteViews views(Context c, Player p) {
        RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.widget);
        Track t = p.current();
        v.setTextViewText(R.id.widget_title, t == null ? "KitChord" : t.title);
        v.setTextViewText(R.id.widget_artist, t == null ? "Tap to choose music" : t.artist);
        v.setImageViewResource(R.id.widget_play,
                p.isPlaying() ? android.R.drawable.ic_media_pause : android.R.drawable.ic_media_play);
        v.setOnClickPendingIntent(R.id.widget_text, PendingIntent.getActivity(c, 0, new Intent(c, MainActivity.class), 0));
        v.setOnClickPendingIntent(R.id.widget_prev, control(c, PlayerService.PREV));
        v.setOnClickPendingIntent(R.id.widget_play, control(c, PlayerService.TOGGLE));
        v.setOnClickPendingIntent(R.id.widget_next, control(c, PlayerService.NEXT));
        return v;
    }

    private static PendingIntent control(Context c, String action) {
        return PendingIntent.getService(c, 0, new Intent(c, PlayerService.class).setAction(action), 0);
    }
}
