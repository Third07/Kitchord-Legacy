package com.music.kitchordlegacy;

import android.Manifest;
import android.app.Activity;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.AsyncTask;
import android.os.Build;
import android.os.Bundle;
import android.provider.MediaStore;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.content.Context;
import android.view.inputmethod.EditorInfo;
import android.widget.*;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;

/** Simple Android 4.4 local and online music player. */
public class MainActivity extends Activity {
    private static final int REQUEST_STORAGE = 41;
    // Public Invidious instance; can be changed here if this server is unavailable.
    private static final String[] APIS = {"https://invidious.nerdvpn.de","https://yt.chocolatemoo53.com","https://invidious.tiekoetter.com","https://inv.nadeko.net"};
    private final ArrayList<Song> localSongs = new ArrayList<Song>();
    private final ArrayList<OnlineSong> onlineSongs = new ArrayList<OnlineSong>();
    private MediaPlayer player;
    private TextView nowPlaying, status;
    private ArrayAdapter<String> localAdapter, onlineAdapter;
    private Button playPause, downloadButton;
    private ListView localList, onlineList;
    private EditText searchBox;
    private LinearLayout root, localPanel, onlinePanel;
    private int localCurrent = -1, onlineCurrent = -1;
    private boolean prepared = false, showingOnline = false;


    private class TrackAdapter extends ArrayAdapter<String>{
        TrackAdapter(){super(MainActivity.this,android.R.layout.simple_list_item_1);}
        @Override public View getView(int position,View convert,android.view.ViewGroup parent){
            TextView row=(TextView)(convert==null?new TextView(MainActivity.this):convert);
            row.setText(getItem(position));row.setTextSize(15);row.setTextColor(0xfff2f5f8);
            row.setGravity(Gravity.CENTER_VERTICAL);row.setPadding(14,10,12,10);
            row.setMinHeight(62);row.setMaxLines(2);
            row.setBackgroundColor(0xff1c2430);
            return row;
        }
    }
\n    private static class Song {
        long id; String title; String artist;
        Song(long i,String t,String a){id=i;title=t;artist=a;}
        Uri uri(){return Uri.withAppendedPath(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,String.valueOf(id));}
    }
    private static class OnlineSong {
        String id,title,author;
        OnlineSong(String i,String t,String a){id=i;title=t;author=a;}
    }

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        if(Build.VERSION.SDK_INT>=23 && checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE)!=PackageManager.PERMISSION_GRANTED){
            requestPermissions(new String[]{Manifest.permission.READ_EXTERNAL_STORAGE,Manifest.permission.WRITE_EXTERNAL_STORAGE},REQUEST_STORAGE);
        } else { buildUi(); loadLocal(); }
    }
    @Override public void onRequestPermissionsResult(int r,String[] p,int[] g){
        super.onRequestPermissionsResult(r,p,g);
        if(r==REQUEST_STORAGE && g.length>0 && g[0]==PackageManager.PERMISSION_GRANTED){buildUi();loadLocal();}
        else if(r==REQUEST_STORAGE){Toast.makeText(this,"Storage permission is needed for local music.",Toast.LENGTH_LONG).show();finish();}
    }

    private void styleButton(Button b,String label){b.setText(label);b.setTextColor(0xffffffff);b.setTextSize(14);b.setAllCaps(false);b.setBackgroundColor(0xff00695c);b.setPadding(6,4,6,4);}
    private TextView text(String value,int size,int color){
        TextView t=new TextView(this);t.setText(value);t.setTextSize(size);t.setTextColor(color);return t;
    }
    private void buildUi(){
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);root.setPadding(6,4,6,4);root.setBackgroundColor(0xff151515);
        TextView title=text("KITCHORD LEGACY",22,0xffffffff);title.setGravity(Gravity.CENTER_VERTICAL);title.setPadding(4,0,4,0);root.addView(title,new LinearLayout.LayoutParams(-1,54));
        nowPlaying=text("Choose a song",16,0xffeeeeee);nowPlaying.setGravity(Gravity.CENTER_VERTICAL);nowPlaying.setSingleLine(true);nowPlaying.setEllipsize(android.text.TextUtils.TruncateAt.END);root.addView(nowPlaying,new LinearLayout.LayoutParams(-1,36));
        status=text("Ready",13,0xff80cbc4);status.setSingleLine(true);status.setEllipsize(android.text.TextUtils.TruncateAt.END);root.addView(status,new LinearLayout.LayoutParams(-1,28));
        LinearLayout tabs=new LinearLayout(this);
        Button localTab=new Button(this);styleButton(localTab,"LOCAL MUSIC");tabs.addView(localTab,new LinearLayout.LayoutParams(0,48,1));
        Button onlineTab=new Button(this);styleButton(onlineTab,"ONLINE");tabs.addView(onlineTab,new LinearLayout.LayoutParams(0,48,1));
        root.addView(tabs);
        localPanel=new LinearLayout(this);localPanel.setOrientation(LinearLayout.VERTICAL);
        TextView localHeading=text("Songs on this phone",13,0xff80cbc4);localPanel.addView(localHeading,new LinearLayout.LayoutParams(-1,32));
        localList=new ListView(this);localAdapter=new TrackAdapter();localList.setAdapter(localAdapter);localList.setDivider(new android.graphics.drawable.ColorDrawable(0xff354052));localList.setDividerHeight(1);localList.setSelector(android.R.drawable.list_selector_background);
        localPanel.addView(localList,new LinearLayout.LayoutParams(-1,0,1));
        onlinePanel=new LinearLayout(this);onlinePanel.setOrientation(LinearLayout.VERTICAL);
        LinearLayout searchRow=new LinearLayout(this);
        searchBox=new EditText(this);searchBox.setSingleLine(true);searchBox.setImeOptions(EditorInfo.IME_ACTION_SEARCH);searchBox.setTextColor(0xffffffff);searchBox.setHintTextColor(0xffaaaaaa);searchBox.setHint("Search songs or artists");
        searchRow.addView(searchBox,new LinearLayout.LayoutParams(0,50,1));
        Button search=new Button(this);styleButton(search,"SEARCH");searchRow.addView(search,new LinearLayout.LayoutParams(-2,50));onlinePanel.addView(searchRow);
        onlineList=new ListView(this);onlineAdapter=new TrackAdapter();onlineList.setAdapter(onlineAdapter);onlineList.setDivider(new android.graphics.drawable.ColorDrawable(0xff354052));onlineList.setDividerHeight(1);onlineList.setSelector(android.R.drawable.list_selector_background);
        onlinePanel.addView(onlineList,new LinearLayout.LayoutParams(-1,0,1));
        root.addView(localPanel,new LinearLayout.LayoutParams(-1,0,1));root.addView(onlinePanel,new LinearLayout.LayoutParams(-1,0,1));onlinePanel.setVisibility(View.GONE);
        LinearLayout controls=new LinearLayout(this);controls.setGravity(Gravity.CENTER);controls.setPadding(0,4,0,0);
        Button prev=new Button(this);styleButton(prev,"PREV");controls.addView(prev,new LinearLayout.LayoutParams(0,52,1));
        playPause=new Button(this);styleButton(playPause,"PLAY / PAUSE");controls.addView(playPause,new LinearLayout.LayoutParams(0,52,2));
        Button next=new Button(this);styleButton(next,"NEXT");controls.addView(next,new LinearLayout.LayoutParams(0,52,1));
        root.addView(controls,new LinearLayout.LayoutParams(-1,58));
        downloadButton=new Button(this);styleButton(downloadButton,"DOWNLOAD SELECTED SONG");downloadButton.setTextSize(13);
        root.addView(downloadButton,new LinearLayout.LayoutParams(-1,44));setContentView(root);

        localTab.setOnClickListener(new View.OnClickListener(){public void onClick(View v){showingOnline=false;localPanel.setVisibility(View.VISIBLE);onlinePanel.setVisibility(View.GONE);}});
        onlineTab.setOnClickListener(new View.OnClickListener(){public void onClick(View v){showingOnline=true;localPanel.setVisibility(View.GONE);onlinePanel.setVisibility(View.VISIBLE);}});
        search.setOnClickListener(new View.OnClickListener(){public void onClick(View v){hideKeyboard();String q=searchBox.getText().toString().trim();if(q.length()>0)searchOnline(q);}});
        searchBox.setOnEditorActionListener(new TextView.OnEditorActionListener(){public boolean onEditorAction(TextView v,int actionId,android.view.KeyEvent event){if(actionId==EditorInfo.IME_ACTION_SEARCH){hideKeyboard();String q=searchBox.getText().toString().trim();if(q.length()>0)searchOnline(q);return true;}return false;}});
        localList.setOnItemClickListener(new AdapterView.OnItemClickListener(){public void onItemClick(AdapterView<?> a,View v,int p,long id){playLocal(p);}});
        onlineList.setOnItemClickListener(new AdapterView.OnItemClickListener(){public void onItemClick(AdapterView<?> a,View v,int p,long id){playOnline(p);}});
        playPause.setOnClickListener(new View.OnClickListener(){public void onClick(View v){toggle();}});
        prev.setOnClickListener(new View.OnClickListener(){public void onClick(View v){if(showingOnline){if(onlineCurrent>0)playOnline(onlineCurrent-1);}else if(localCurrent>0)playLocal(localCurrent-1);}});
        next.setOnClickListener(new View.OnClickListener(){public void onClick(View v){if(showingOnline){if(onlineCurrent+1<onlineSongs.size())playOnline(onlineCurrent+1);}else if(localCurrent+1<localSongs.size())playLocal(localCurrent+1);}});
        downloadButton.setOnClickListener(new View.OnClickListener(){public void onClick(View v){downloadSelectedOnline();}});
    }
    private void loadLocal(){
        localSongs.clear();localAdapter.clear();Cursor c=null;
        try{
            String[] cols={MediaStore.Audio.Media._ID,MediaStore.Audio.Media.TITLE,MediaStore.Audio.Media.ARTIST};
            c=getContentResolver().query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,cols,MediaStore.Audio.Media.IS_MUSIC+"!=0",null,MediaStore.Audio.Media.TITLE+" ASC");
            if(c!=null)while(c.moveToNext()){Song s=new Song(c.getLong(0),c.getString(1),c.getString(2));localSongs.add(s);localAdapter.add(s.title+"\n"+s.artist);}
        }catch(Exception e){status.setText("Local scan failed");}finally{if(c!=null)c.close();}
        if(localSongs.isEmpty())status.setText("No local music found");
        else status.setText(localSongs.size()+" local songs");
    }
    private void hideKeyboard(){try{InputMethodManager imm=(InputMethodManager)getSystemService(Context.INPUT_METHOD_SERVICE);if(imm!=null)imm.hideSoftInputFromWindow(searchBox.getWindowToken(),0);searchBox.clearFocus();}catch(Exception ignored){}}
    private void searchOnline(final String query){
        status.setText("Searching online…");onlineAdapter.clear();onlineSongs.clear();
        new AsyncTask<Void,Void,String>(){
            protected String doInBackground(Void... v){
                try{return request("/api/v1/search?q="+URLEncoder.encode(query,"UTF-8")+"&type=video&region=PH");}
                catch(Exception e){return "ERROR:"+e.getMessage();}
            }
            protected void onPostExecute(String result){
                if(result==null||result.startsWith("ERROR:")){status.setText("Search failed. Try again later.");Toast.makeText(MainActivity.this,"Online search unavailable: "+(result==null?"no response":result.substring(6))+". Check that this is version 0.2 and Wi-Fi is connected.",Toast.LENGTH_LONG).show();return;}
                try{
                    JSONArray arr=new JSONArray(result);
                    for(int i=0;i<arr.length();i++){JSONObject o=arr.getJSONObject(i);if("video".equals(o.optString("type"))){OnlineSong s=new OnlineSong(o.optString("videoId"),o.optString("title","Untitled"),o.optString("author",""));if(s.id.length()>0){onlineSongs.add(s);onlineAdapter.add(s.title+"\n"+s.author);}}}
                    status.setText(onlineSongs.size()+" online results. Tap one to play.");
                    if(onlineSongs.isEmpty())status.setText("No results found");
                }catch(Exception e){status.setText("Could not read search results");}
            }
        }.execute();
    }
    private void playLocal(int p){
        if(p<0||p>=localSongs.size())return;final Song s=localSongs.get(p);localCurrent=p;startPlayer(s.title+" — "+s.artist,null,s.uri().toString());
    }
    private void playOnline(final int p){
        if(p<0||p>=onlineSongs.size())return;final OnlineSong s=onlineSongs.get(p);onlineCurrent=p;
        status.setText("Getting audio stream…");nowPlaying.setText(s.title);playPause.setText("WAIT");
        new AsyncTask<Void,Void,String>(){
            protected String doInBackground(Void... v){
                try{
                    JSONObject video=new JSONObject(request("/api/v1/videos/"+s.id+"?local=true"));
                    JSONArray formats=video.optJSONArray("adaptiveFormats");
                    if(formats!=null){
                        String fallback=null;int best=-1;
                        for(int i=0;i<formats.length();i++){
                            JSONObject f=formats.getJSONObject(i);String type=f.optString("type");String url=f.optString("url");
                            if(type.startsWith("audio/mp4") && type.toLowerCase().contains("mp4a") && url.length()>0){int rate=f.optInt("bitrate",0);if(rate>best){best=rate;fallback=url;}}
                        }
                        if(fallback!=null)return "URL:"+fallback;
                    }
                    return "ERROR:No compatible MP4 audio stream";
                }catch(Exception e){return "ERROR:"+e.getMessage();}
            }
            protected void onPostExecute(String stream){
                if(stream==null||stream.startsWith("ERROR:")){status.setText("Could not get stream");playPause.setText("PLAY");Toast.makeText(MainActivity.this,"Streaming failed: "+(stream==null?"no response":stream.substring(6)),Toast.LENGTH_LONG).show();return;}
                if(!stream.startsWith("URL:")){status.setText("Invalid stream response");playPause.setText("PLAY");return;}
                status.setText("Downloading audio for Android 4.4…");
                new AsyncTask<String,Void,String>(){
                    protected String doInBackground(String... args){
                        try{return downloadAudio(args[0],s.id);}
                        catch(Exception e){return "ERROR:"+e.getMessage();}
                    }
                    protected void onPostExecute(String file){
                        if(file==null||file.startsWith("ERROR:")){
                            status.setText("Audio download failed");playPause.setText("PLAY");
                            Toast.makeText(MainActivity.this,"Stream download failed: "+(file==null?"no response":file.substring(6)),Toast.LENGTH_LONG).show();return;
                        }
                        startPlayer(s.title+" — "+s.author,null,file);
                    }
                }.execute(stream.substring(4));
            }
        }.execute();
    }

    private void downloadSelectedOnline(){
        if(onlineCurrent<0||onlineCurrent>=onlineSongs.size()){
            Toast.makeText(this,"Select an online song first.",Toast.LENGTH_SHORT).show();return;
        }
        final OnlineSong song=onlineSongs.get(onlineCurrent);
        downloadButton.setEnabled(false);status.setText("Preparing download…");
        new AsyncTask<Void,Void,String>(){
            protected String doInBackground(Void... v){
                try{
                    JSONObject video=new JSONObject(request("/api/v1/videos/"+song.id+"?local=true"));
                    JSONArray formats=video.optJSONArray("adaptiveFormats");String url=null;int best=-1;
                    if(formats!=null)for(int i=0;i<formats.length();i++){
                        JSONObject f=formats.getJSONObject(i);String type=f.optString("type");String u=f.optString("url");
                        if(type.startsWith("audio/mp4")&&type.toLowerCase().contains("mp4a")&&u.length()>0){
                            int rate=f.optInt("bitrate",0);if(rate>best){best=rate;url=u;}
                        }
                    }
                    if(url==null)throw new Exception("No compatible AAC audio stream");
                    java.io.File music=android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_MUSIC);
                    java.io.File folder=new java.io.File(music,"Kitchord Legacy");
                    if(!folder.exists()&&!folder.mkdirs())throw new Exception("Cannot create Music/Kitchord Legacy");
                    String safe=song.title.replace('/','_').replace(':','_').trim();
                    if(safe.length()==0)safe="Kitchord song";
                    java.io.File target=new java.io.File(folder,safe+"_"+song.id+".m4a");
                    java.io.File temp=new java.io.File(folder,safe+"_"+song.id+".part");
                    HttpURLConnection con=(HttpURLConnection)new URL(url).openConnection();
                    con.setConnectTimeout(20000);con.setReadTimeout(90000);con.setInstanceFollowRedirects(true);
                    con.setRequestProperty("User-Agent","Mozilla/5.0 (Linux; Android 4.4) AppleWebKit/537.36 Chrome/80.0 Mobile Safari/537.36");
                    con.setRequestProperty("Accept","*/*");
                    int code=con.getResponseCode();
                    if(code<200||code>=300){con.disconnect();throw new Exception("Audio server HTTP "+code);}
                    InputStream in=con.getInputStream();java.io.FileOutputStream out=new java.io.FileOutputStream(temp);
                    byte[] buf=new byte[16384];int n;long total=0;
                    while((n=in.read(buf))!=-1){out.write(buf,0,n);total+=n;}
                    out.close();in.close();con.disconnect();
                    if(total<1024){temp.delete();throw new Exception("Audio response too small");}
                    if(target.exists())target.delete();
                    if(!temp.renameTo(target))throw new Exception("Could not finish saving file");
                    return target.getAbsolutePath();
                }catch(Exception e){return "ERROR:"+e.getMessage();}
            }
            protected void onPostExecute(String result){
                downloadButton.setEnabled(true);
                if(result==null||result.startsWith("ERROR:")){
                    status.setText("Download failed");
                    Toast.makeText(MainActivity.this,result==null?"Download failed":result.substring(6),Toast.LENGTH_LONG).show();return;
                }
                android.media.MediaScannerConnection.scanFile(MainActivity.this,new String[]{result},new String[]{"audio/mp4"},null);
                status.setText("Downloaded to Music/Kitchord Legacy");
                Toast.makeText(MainActivity.this,"Song saved locally.",Toast.LENGTH_LONG).show();
                loadLocal();
            }
        }.execute();
    }
\n    private String downloadAudio(String address,String videoId)throws Exception{
        HttpURLConnection c=null;
        java.io.File target=new java.io.File(getCacheDir(),"audio_"+videoId+".m4a");
        java.io.File temp=new java.io.File(getCacheDir(),"audio_"+videoId+".part");
        try{
            c=(HttpURLConnection)new URL(address).openConnection();
            c.setInstanceFollowRedirects(true);
            c.setConnectTimeout(20000);c.setReadTimeout(60000);
            c.setRequestProperty("User-Agent","Mozilla/5.0 (Linux; Android 4.4) AppleWebKit/537.36 Chrome/80.0 Mobile Safari/537.36");
            c.setRequestProperty("Accept","*/*");
            c.setRequestProperty("Connection","keep-alive");
            int code=c.getResponseCode();
            if(code<200||code>=300)throw new Exception("Audio server HTTP "+code);
            String contentType=c.getContentType();
            if(contentType!=null && (contentType.contains("text/html")||contentType.contains("application/json")))throw new Exception("Server returned "+contentType+" instead of audio");
            InputStream in=c.getInputStream();
            java.io.FileOutputStream out=new java.io.FileOutputStream(temp);
            byte[] buffer=new byte[16384];int count;long total=0;
            while((count=in.read(buffer))!=-1){out.write(buffer,0,count);total+=count;}
            out.flush();out.close();in.close();
            if(total<1024)throw new Exception("Audio response too small ("+total+" bytes)");
            if(target.exists())target.delete();
            if(!temp.renameTo(target))throw new Exception("Could not save audio cache");
            return target.getAbsolutePath();
        }finally{if(c!=null)c.disconnect();if(temp.exists())temp.delete();}
    }
    private String request(String path)throws Exception{
        String lastError="No Invidious server responded";
        for(int i=0;i<APIS.length;i++){
            HttpURLConnection c=null;
            try{
                c=(HttpURLConnection)new URL(APIS[i]+path).openConnection();
                c.setConnectTimeout(10000);c.setReadTimeout(15000);
                c.setRequestProperty("User-Agent","Mozilla/5.0 (Linux; Android 4.4) KitchordLegacy/0.3");
                c.setRequestProperty("Accept","application/json");
                int code=c.getResponseCode();
                if(code!=200){lastError="Server "+(i+1)+" returned HTTP "+code;continue;}
                InputStream in=c.getInputStream();
                BufferedReader r=new BufferedReader(new InputStreamReader(in,"UTF-8"));
                StringBuilder b=new StringBuilder();String line;
                while((line=r.readLine())!=null)b.append(line);
                r.close();return b.toString();
            }catch(Exception e){lastError=e.getClass().getSimpleName()+": "+e.getMessage();}
            finally{if(c!=null)c.disconnect();}
        }
        throw new Exception(lastError);
    }
    private void startPlayer(final String label,String unused,String source){
        releasePlayer();nowPlaying.setText(label);status.setText("Loading audio…");playPause.setText("WAIT");
        try{
            player=new MediaPlayer();player.setAudioStreamType(AudioManager.STREAM_MUSIC);
            if(source.startsWith("content:")) {
                player.setDataSource(this,Uri.parse(source));
            } else if(source.startsWith("/")) {
                player.setDataSource(source);
            } else {
                Map<String,String> headers=new HashMap<String,String>();
                headers.put("User-Agent","Mozilla/5.0 (Linux; Android 4.4) AppleWebKit/537.36 Chrome/80.0 Mobile Safari/537.36");
                headers.put("Accept","*/*");
                headers.put("Connection","keep-alive");
                player.setDataSource(this,Uri.parse(source),headers);
            }
            player.setOnPreparedListener(new MediaPlayer.OnPreparedListener(){public void onPrepared(MediaPlayer mp){prepared=true;mp.start();playPause.setText("PAUSE");status.setText("Playing");}});
            player.setOnCompletionListener(new MediaPlayer.OnCompletionListener(){public void onCompletion(MediaPlayer mp){if(showingOnline){if(onlineCurrent+1<onlineSongs.size())playOnline(onlineCurrent+1);else playPause.setText("PLAY");}else{if(localCurrent+1<localSongs.size())playLocal(localCurrent+1);else playPause.setText("PLAY");}}});
            player.setOnErrorListener(new MediaPlayer.OnErrorListener(){public boolean onError(MediaPlayer mp,int what,int extra){
                String detail="Playback error "+what+":"+extra;
                if(extra==-1004)detail="Stream I/O error (-1004). Server rejected or disconnected the audio request.";
                else if(extra==-1010)detail="Unsupported audio format (-1010).";
                else if(extra==-1007)detail="Corrupt audio stream (-1007).";
                status.setText(detail);playPause.setText("PLAY");
                Toast.makeText(MainActivity.this,detail,Toast.LENGTH_LONG).show();
                releasePlayer();return true;
            }});
            player.prepareAsync();
        }catch(Exception e){status.setText("Cannot play audio: "+e.getMessage());playPause.setText("PLAY");releasePlayer();}
    }
    private void toggle(){
        if(player==null){if(showingOnline){if(onlineCurrent>=0)playOnline(onlineCurrent);}else if(!localSongs.isEmpty())playLocal(localCurrent<0?0:localCurrent);return;}
        if(!prepared)return;
        if(player.isPlaying()){player.pause();playPause.setText("PLAY");status.setText("Paused");}
        else{player.start();playPause.setText("PAUSE");status.setText("Playing");}
    }
    private void releasePlayer(){prepared=false;if(player!=null){try{player.stop();}catch(Exception ignored){}try{player.release();}catch(Exception ignored){}player=null;}}
    @Override protected void onDestroy(){releasePlayer();super.onDestroy();}
}