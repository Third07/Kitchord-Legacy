package com.music.kitchordlegacy;

import android.Manifest;
import android.app.Activity;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.MediaStore;
import android.view.Gravity;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;
import java.io.IOException;
import java.util.ArrayList;

/** Minimal API-19-compatible local-player foundation. */
public class MainActivity extends Activity {
    private static final int REQUEST_STORAGE = 41;
    private final ArrayList<Song> songs = new ArrayList<Song>();
    private MediaPlayer player;
    private TextView nowPlaying;
    private ArrayAdapter<String> adapter;
    private Button playPause;
    private int current = -1;
    private boolean prepared = false;

    private static class Song {
        long id; String title; String artist;
        Song(long id, String title, String artist) { this.id=id; this.title=title; this.artist=artist; }
        Uri uri() { return Uri.withAppendedPath(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, String.valueOf(id)); }
    }

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        if (Build.VERSION.SDK_INT >= 23 && checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.READ_EXTERNAL_STORAGE}, REQUEST_STORAGE);
        } else {
            buildUi();
            loadSongs();
        }
    }

    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        if (requestCode == REQUEST_STORAGE && results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED) {
            buildUi(); loadSongs();
        } else if (requestCode == REQUEST_STORAGE) {
            Toast.makeText(this, "Storage permission is needed to list local music.", Toast.LENGTH_LONG).show();
            finish();
        }
    }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this); root.setOrientation(LinearLayout.VERTICAL); root.setPadding(16,16,16,12); root.setBackgroundColor(0xff151515);
        TextView title = new TextView(this); title.setText("Kitchord Legacy"); title.setTextColor(0xffffffff); title.setTextSize(24); title.setGravity(Gravity.CENTER_VERTICAL); root.addView(title, new LinearLayout.LayoutParams(-1,56));
        nowPlaying = new TextView(this); nowPlaying.setText("Choose a song from your phone"); nowPlaying.setTextColor(0xffcccccc); nowPlaying.setTextSize(15); nowPlaying.setGravity(Gravity.CENTER_VERTICAL); root.addView(nowPlaying, new LinearLayout.LayoutParams(-1,56));
        LinearLayout controls = new LinearLayout(this); controls.setGravity(Gravity.CENTER);
        Button previous = new Button(this); previous.setText("|<"); controls.addView(previous);
        playPause = new Button(this); playPause.setText("Play"); controls.addView(playPause);
        Button next = new Button(this); next.setText(">|"); controls.addView(next);
        root.addView(controls, new LinearLayout.LayoutParams(-1,56));
        TextView heading = new TextView(this); heading.setText("LOCAL MUSIC"); heading.setTextColor(0xff80cbc4); heading.setTextSize(12); root.addView(heading, new LinearLayout.LayoutParams(-1,36));
        ListView list = new ListView(this); adapter = new ArrayAdapter<String>(this, android.R.layout.simple_list_item_1); list.setAdapter(adapter); root.addView(list, new LinearLayout.LayoutParams(-1,0,1));
        list.setOnItemClickListener(new AdapterView.OnItemClickListener(){ public void onItemClick(AdapterView<?> p, View v, int pos, long id){ play(pos); }});
        playPause.setOnClickListener(new View.OnClickListener(){ public void onClick(View v){ toggle(); }});
        previous.setOnClickListener(new View.OnClickListener(){ public void onClick(View v){ if(current>0) play(current-1); }});
        next.setOnClickListener(new View.OnClickListener(){ public void onClick(View v){ if(current+1<songs.size()) play(current+1); }});
        setContentView(root);
    }

    private void loadSongs() {
        songs.clear(); adapter.clear();
        Cursor c = null;
        try {
            String[] cols = { MediaStore.Audio.Media._ID, MediaStore.Audio.Media.TITLE, MediaStore.Audio.Media.ARTIST };
            c = getContentResolver().query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, cols, MediaStore.Audio.Media.IS_MUSIC + "!=0", null, MediaStore.Audio.Media.TITLE + " ASC");
            if(c != null) while(c.moveToNext()) {
                Song s = new Song(c.getLong(0), c.getString(1), c.getString(2)); songs.add(s); adapter.add(s.title + "\n" + s.artist);
            }
        } catch(Exception e) { Toast.makeText(this, "Could not scan music: " + e.getMessage(), Toast.LENGTH_LONG).show(); }
        finally { if(c != null) c.close(); }
        if(songs.isEmpty()) nowPlaying.setText("No local music found. Add MP3 files and reopen.");
    }

    private void play(int index) {
        if(index<0 || index>=songs.size()) return;
        releasePlayer(); current=index; final Song song=songs.get(index);
        nowPlaying.setText("Loading: " + song.title); playPause.setText("Loading");
        try {
            player = new MediaPlayer(); player.setAudioStreamType(AudioManager.STREAM_MUSIC);
            player.setDataSource(this, song.uri());
            player.setOnPreparedListener(new MediaPlayer.OnPreparedListener(){ public void onPrepared(MediaPlayer mp){ prepared=true; mp.start(); playPause.setText("Pause"); nowPlaying.setText(song.title + " — " + song.artist); }});
            player.setOnCompletionListener(new MediaPlayer.OnCompletionListener(){ public void onCompletion(MediaPlayer mp){ if(current+1<songs.size()) play(current+1); else playPause.setText("Play"); }});
            player.setOnErrorListener(new MediaPlayer.OnErrorListener(){ public boolean onError(MediaPlayer mp,int what,int extra){ nowPlaying.setText("Playback error ("+what+":"+extra+")"); playPause.setText("Play"); releasePlayer(); return true; }});
            player.prepareAsync();
        } catch(IOException e) { nowPlaying.setText("Cannot play this file"); releasePlayer(); }
    }
    private void toggle() {
        if(player==null) { if(!songs.isEmpty()) play(current<0?0:current); return; }
        if(!prepared) return;
        if(player.isPlaying()) { player.pause(); playPause.setText("Play"); } else { player.start(); playPause.setText("Pause"); }
    }
    private void releasePlayer() { prepared=false; if(player!=null){ try{player.stop();}catch(Exception ignored){} try{player.release();}catch(Exception ignored){} player=null; } }
    @Override protected void onDestroy(){ releasePlayer(); super.onDestroy(); }
}
