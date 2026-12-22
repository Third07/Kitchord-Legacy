package com.music.kitchordlegacy;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.view.KeyEvent;

/** Headset, Bluetooth and lock screen buttons. */
public class MediaButtons extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent i) {
        KeyEvent e = i.getParcelableExtra(Intent.EXTRA_KEY_EVENT);
        if (e == null || e.getAction() != KeyEvent.ACTION_DOWN || e.getRepeatCount() > 0) return;
        Player p = Player.get(c);
        switch (e.getKeyCode()) {
            case KeyEvent.KEYCODE_HEADSETHOOK:
            case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE: p.toggle(); break;
            case KeyEvent.KEYCODE_MEDIA_PLAY: p.resume(); break;
            case KeyEvent.KEYCODE_MEDIA_PAUSE: p.pause(); break;
            case KeyEvent.KEYCODE_MEDIA_NEXT: p.next(); break;
            case KeyEvent.KEYCODE_MEDIA_PREVIOUS: p.previous(); break;
            case KeyEvent.KEYCODE_MEDIA_STOP: p.stop(); break;
        }
    }
}
