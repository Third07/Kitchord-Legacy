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
    private Button playPause;
    private ListView localList, onlineList;
    private EditText searchBox;
    private LinearLayout root, localPanel, onlinePanel;
    private int localCurrent = -1, onlineCurrent = -1;
    private boolean prepared = false, showingOnline = false;
    private String currentLabel = "Nothing playing";
    private boolean favorite = false;


    private int dp(int value){return (int)(value*getResources().getDisplayMetrics().density+0.5f);}

    private class TrackAdapter extends ArrayAdapter<String>{
        TrackAdapter(){super(MainActivity.this,android.R.layout.simple_list_item_1);}
        @Override public View getView(int position,View convert,android.view.ViewGroup parent){
            TextView row=(TextView)(convert==null?new TextView(MainActivity.this):convert);
            row.setText(getItem(position));row.setTextSize(15);row.setTextColor(0xffedf2f4);
            row.setGravity(Gravity.CENTER_VERTICAL);row.setPadding(dp(14),dp(7),dp(12),dp(7));
            row.setMinHeight(dp(58));row.setMaxLines(2);row.setLineSpacing(dp(1),1.0f);
            row.setBackgroundColor(0xff101418);return row;
        }
    }

    private static class Song {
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
        if(Build.VERSION.SDK_INT>=23 && (checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE)!=PackageManager.PERMISSION_GRANTED || checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE)!=PackageManager.PERMISSION_GRANTED)){
            requestPermissions(new String[]{Manifest.permission.READ_EXTERNAL_STORAGE,Manifest.permission.WRITE_EXTERNAL_STORAGE},REQUEST_STORAGE);
        } else { buildUi(); loadLocal(); }
    }
    @Override public void onRequestPermissionsResult(int r,String[] p,int[] g){
        super.onRequestPermissionsResult(r,p,g);
        if(r==REQUEST_STORAGE && g.length>=2 && g[0]==PackageManager.PERMISSION_GRANTED && g[1]==PackageManager.PERMISSION_GRANTED){buildUi();loadLocal();}
        else if(r==REQUEST_STORAGE){Toast.makeText(this,"Storage permission is needed for music and downloads.",Toast.LENGTH_LONG).show();finish();}
    }

    private android.graphics.drawable.GradientDrawable shape(int color,int radius){
        android.graphics.drawable.GradientDrawable d=new android.graphics.drawable.GradientDrawable();
        d.setColor(color);d.setCornerRadius(dp(radius));return d;
    }
    private void styleButton(Button b,String label){
        b.setText(label);b.setTextColor(0xffffffff);b.setTextSize(13);b.setAllCaps(false);
        b.setGravity(Gravity.CENTER);b.setPadding(dp(8),dp(4),dp(8),dp(4));b.setBackground(shape(0xff26343d,18));
    }
    private TextView text(String value,int size,int color){
        TextView t=new TextView(this);t.setText(value);t.setTextSize(size);t.setTextColor(color);return t;
    }
    private void buildUi(){
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(12),dp(6),dp(12),dp(8));root.setBackgroundColor(0xff101418);

        LinearLayout header=new LinearLayout(this);header.setGravity(Gravity.CENTER_VERTICAL);
        TextView brand=text("kitchord",25,0xfff5f7fa);brand.setTypeface(null,1);
        header.addView(brand,new LinearLayout.LayoutParams(0,dp(46),1));
        TextView legacy=text("●  LEGACY",10,0xff25c7a5);legacy.setGravity(Gravity.CENTER_VERTICAL);
        header.addView(legacy,new LinearLayout.LayoutParams(-2,dp(40)));
        root.addView(header,new LinearLayout.LayoutParams(-1,dp(46)));

        status=text("Your music, in one place",11,0xff8fa1ab);
        status.setSingleLine(true);status.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams statusLp=new LinearLayout.LayoutParams(-1,dp(20));statusLp.bottomMargin=dp(8);
        root.addView(status,statusLp);

        LinearLayout tabs=new LinearLayout(this);tabs.setPadding(dp(3),dp(3),dp(3),dp(3));
        tabs.setBackground(shape(0xff202a31,20));
        final Button localTab=new Button(this);styleButton(localTab,"LIBRARY");
        localTab.setBackground(shape(0xff087f70,17));
        tabs.addView(localTab,new LinearLayout.LayoutParams(0,dp(40),1));
        final Button onlineTab=new Button(this);styleButton(onlineTab,"DISCOVER");
        tabs.addView(onlineTab,new LinearLayout.LayoutParams(0,dp(40),1));
        LinearLayout.LayoutParams tabsLp=new LinearLayout.LayoutParams(-1,-2);tabsLp.bottomMargin=dp(10);
        root.addView(tabs,tabsLp);

        localPanel=new LinearLayout(this);localPanel.setOrientation(LinearLayout.VERTICAL);
        TextView localHeading=text("ON THIS DEVICE",11,0xff25c7a5);localHeading.setTypeface(null,1);
        localHeading.setPadding(dp(2),0,0,0);
        localPanel.addView(localHeading,new LinearLayout.LayoutParams(-1,dp(26)));
        localList=new ListView(this);localAdapter=new TrackAdapter();localList.setAdapter(localAdapter);
        localList.setDivider(new android.graphics.drawable.ColorDrawable(0xff29343b));
        localList.setDividerHeight(dp(1));localList.setCacheColorHint(0x00000000);
        localList.setBackgroundColor(0xff101418);
        localPanel.addView(localList,new LinearLayout.LayoutParams(-1,0,1));

        onlinePanel=new LinearLayout(this);onlinePanel.setOrientation(LinearLayout.VERTICAL);
        LinearLayout searchRow=new LinearLayout(this);searchRow.setGravity(Gravity.CENTER_VERTICAL);
        searchBox=new EditText(this);searchBox.setSingleLine(true);searchBox.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        searchBox.setTextColor(0xffffffff);searchBox.setHintTextColor(0xff8c9aa3);
        searchBox.setHint("Artist, song or album");searchBox.setTextSize(14);
        searchBox.setPadding(dp(14),0,dp(10),0);searchBox.setBackground(shape(0xff202a31,18));
        searchRow.addView(searchBox,new LinearLayout.LayoutParams(0,dp(44),1));
        Button search=new Button(this);styleButton(search,"SEARCH");search.setBackground(shape(0xff087f70,18));
        LinearLayout.LayoutParams searchLp=new LinearLayout.LayoutParams(dp(88),dp(44));searchLp.leftMargin=dp(8);
        searchRow.addView(search,searchLp);onlinePanel.addView(searchRow);
        onlineList=new ListView(this);onlineAdapter=new TrackAdapter();onlineList.setAdapter(onlineAdapter);
        onlineList.setDivider(new android.graphics.drawable.ColorDrawable(0xff29343b));
        onlineList.setDividerHeight(dp(1));onlineList.setCacheColorHint(0x00000000);
        onlineList.setBackgroundColor(0xff101418);
        LinearLayout.LayoutParams onlineLp=new LinearLayout.LayoutParams(-1,0,1);onlineLp.topMargin=dp(7);
        onlinePanel.addView(onlineList,onlineLp);

        root.addView(localPanel,new LinearLayout.LayoutParams(-1,0,1));
        root.addView(onlinePanel,new LinearLayout.LayoutParams(-1,0,1));onlinePanel.setVisibility(View.GONE);

        LinearLayout playerCard=new LinearLayout(this);playerCard.setOrientation(LinearLayout.VERTICAL);
        playerCard.setPadding(dp(10),dp(7),dp(10),dp(7));playerCard.setBackground(shape(0xff202a31,16));
        LinearLayout.LayoutParams playerLp=new LinearLayout.LayoutParams(-1,-2);playerLp.topMargin=dp(8);
        root.addView(playerCard,playerLp);
        nowPlaying=text("Nothing playing",14,0xffffffff);nowPlaying.setTypeface(null,1);
        nowPlaying.setSingleLine(true);nowPlaying.setEllipsize(android.text.TextUtils.TruncateAt.END);
        playerCard.addView(nowPlaying,new LinearLayout.LayoutParams(-1,dp(26)));
        LinearLayout controls=new LinearLayout(this);controls.setGravity(Gravity.CENTER_VERTICAL);
        Button prev=new Button(this);styleButton(prev,"|◀");
        controls.addView(prev,new LinearLayout.LayoutParams(0,dp(40),1));
        playPause=new Button(this);styleButton(playPause,"▶  PLAY");playPause.setTextSize(14);
        playPause.setBackground(shape(0xff087f70,22));
        LinearLayout.LayoutParams playLp=new LinearLayout.LayoutParams(0,dp(40),1.5f);
        playLp.leftMargin=dp(6);playLp.rightMargin=dp(6);controls.addView(playPause,playLp);
        Button next=new Button(this);styleButton(next,"▶|");
        controls.addView(next,new LinearLayout.LayoutParams(0,dp(40),1));
        playerCard.addView(controls);
        playerCard.setOnClickListener(new View.OnClickListener(){public void onClick(View v){showFullPlayer();}});
        setContentView(root);

        localTab.setOnClickListener(new View.OnClickListener(){public void onClick(View v){
            showingOnline=false;localPanel.setVisibility(View.VISIBLE);onlinePanel.setVisibility(View.GONE);
            localTab.setBackground(shape(0xff087f70,17));onlineTab.setBackground(shape(0xff202a31,17));
        }});
        onlineTab.setOnClickListener(new View.OnClickListener(){public void onClick(View v){
            showingOnline=true;localPanel.setVisibility(View.GONE);onlinePanel.setVisibility(View.VISIBLE);
            onlineTab.setBackground(shape(0xff087f70,17));localTab.setBackground(shape(0xff202a31,17));
        }});
        search.setOnClickListener(new View.OnClickListener(){public void onClick(View v){
            hideKeyboard();String q=searchBox.getText().toString().trim();if(q.length()>0)searchOnline(q);
        }});
        searchBox.setOnEditorActionListener(new TextView.OnEditorActionListener(){public boolean onEditorAction(TextView v,int actionId,android.view.KeyEvent event){
            if(actionId==EditorInfo.IME_ACTION_SEARCH){hideKeyboard();String q=searchBox.getText().toString().trim();if(q.length()>0)searchOnline(q);return true;}return false;
        }});
        localList.setOnItemClickListener(new AdapterView.OnItemClickListener(){public void onItemClick(AdapterView<?> a,View v,int p,long id){playLocal(p);}});
        onlineList.setOnItemClickListener(new AdapterView.OnItemClickListener(){public void onItemClick(AdapterView<?> a,View v,int p,long id){playOnline(p);}});
        onlineList.setOnItemLongClickListener(new AdapterView.OnItemLongClickListener(){public boolean onItemLongClick(AdapterView<?> a,View v,final int p,long id){
            final OnlineSong song=onlineSongs.get(p);
            final String[] actions={"Play now","Download to phone","Cancel"};
            new android.app.AlertDialog.Builder(MainActivity.this).setTitle(song.title).setItems(actions,new android.content.DialogInterface.OnClickListener(){
                public void onClick(android.content.DialogInterface d,int which){
                    if(which==0)playOnline(p);
                    else if(which==1){onlineCurrent=p;downloadSelectedOnline();}
                }
            }).show();return true;
        }});
        playPause.setOnClickListener(new View.OnClickListener(){public void onClick(View v){toggle();}});
        prev.setOnClickListener(new View.OnClickListener(){public void onClick(View v){
            if(showingOnline){if(onlineCurrent>0)playOnline(onlineCurrent-1);}else if(localCurrent>0)playLocal(localCurrent-1);
        }});
        next.setOnClickListener(new View.OnClickListener(){public void onClick(View v){
            if(showingOnline){if(onlineCurrent+1<onlineSongs.size())playOnline(onlineCurrent+1);}else if(localCurrent+1<localSongs.size())playLocal(localCurrent+1);
        }});
    }
    private void loadLocal(){
        localSongs.clear();localAdapter.clear();Cursor c=null;
        try{
            String[] cols={MediaStore.Audio.Media._ID,MediaStore.Audio.Media.TITLE,MediaStore.Audio.Media.ARTIST};
            c=getContentResolver().query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,cols,MediaStore.Audio.Media.IS_MUSIC+"!=0",null,MediaStore.Audio.Media.TITLE+" ASC");
            if(c!=null)while(c.moveToNext()){Song s=new Song(c.getLong(0),c.getString(1),c.getString(2));localSongs.add(s);localAdapter.add(s.title+"\n"+s.artist);}
        }catch(Exception e){status.setText("Local scan failed");}finally{if(c!=null)c.close();}
        if(localSongs.isEmpty())status.setText("Your music, in one place · No local songs yet");
        else status.setText(localSongs.size()+" songs on this device");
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
        status.setText("Preparing download…");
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

    private void pruneAudioCache(String keepVideoId){
        java.io.File[] files=getCacheDir().listFiles();
        if(files==null)return;
        String keepName="audio_"+keepVideoId+".m4a";
        for(int i=0;i<files.length;i++){
            String name=files[i].getName();
            if(name.startsWith("audio_") && !name.equals(keepName) && (name.endsWith(".m4a") || name.endsWith(".part")))files[i].delete();
        }
    }

    private String downloadAudio(String address,String videoId)throws Exception{
        HttpURLConnection c=null;
        java.io.File target=new java.io.File(getCacheDir(),"audio_"+videoId+".m4a");
        java.io.File temp=new java.io.File(getCacheDir(),"audio_"+videoId+".part");
        pruneAudioCache(videoId);
        if(target.exists() && target.length()>1024)return target.getAbsolutePath();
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
        releasePlayer();currentLabel=label;nowPlaying.setText(label);status.setText("Loading audio…");playPause.setText("WAIT");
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

    private void showFullPlayer(){
        final android.app.Dialog d=new android.app.Dialog(this,android.R.style.Theme_Black_NoTitleBar_Fullscreen);
        LinearLayout page=new LinearLayout(this);page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(dp(22),dp(16),dp(22),dp(18));page.setBackgroundColor(0xff090a0e);
        LinearLayout top=new LinearLayout(this);top.setGravity(Gravity.CENTER_VERTICAL);
        Button close=new Button(this);styleButton(close,"⌄");top.addView(close,new LinearLayout.LayoutParams(dp(48),dp(44)));
        TextView heading=text("NOW PLAYING",11,0xffaab4c0);heading.setGravity(Gravity.CENTER);
        top.addView(heading,new LinearLayout.LayoutParams(0,dp(44),1));
        final Button more=new Button(this);styleButton(more,"⋮");top.addView(more,new LinearLayout.LayoutParams(dp(48),dp(44)));page.addView(top);
        TextView art=text("♪",100,0xffb9b5ff);art.setGravity(Gravity.CENTER);art.setBackground(shape(0xff202a36,26));
        LinearLayout.LayoutParams artLp=new LinearLayout.LayoutParams(-1,0,1);artLp.topMargin=dp(24);artLp.bottomMargin=dp(24);page.addView(art,artLp);
        LinearLayout info=new LinearLayout(this);info.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout labels=new LinearLayout(this);labels.setOrientation(LinearLayout.VERTICAL);
        TextView title=text(currentLabel,21,0xfff4f4f7);title.setTypeface(null,1);title.setMaxLines(2);title.setEllipsize(android.text.TextUtils.TruncateAt.END);labels.addView(title);
        String artistName=showingOnline&&onlineCurrent>=0&&onlineCurrent<onlineSongs.size()?onlineSongs.get(onlineCurrent).author:(localCurrent>=0&&localCurrent<localSongs.size()?localSongs.get(localCurrent).artist:"Kitchord Legacy");
        labels.addView(text(artistName,15,0xff9ca3af));info.addView(labels,new LinearLayout.LayoutParams(0,-2,1));
        final Button like=new Button(this);styleButton(like,favorite?"♥":"♡");like.setTextSize(22);info.addView(like,new LinearLayout.LayoutParams(dp(52),dp(48)));page.addView(info);
        TextView from=text(showingOnline?"Playing from Discover":"Playing from Library",12,0xff87919d);LinearLayout.LayoutParams fromLp=new LinearLayout.LayoutParams(-1,-2);fromLp.topMargin=dp(6);page.addView(from,fromLp);
        SeekBar seek=new SeekBar(this);seek.setMax(1000);LinearLayout.LayoutParams seekLp=new LinearLayout.LayoutParams(-1,-2);seekLp.topMargin=dp(22);page.addView(seek,seekLp);
        LinearLayout times=new LinearLayout(this);TextView elapsed=text("0:00",12,0xffaab4c0);TextView duration=text("—:—",12,0xffaab4c0);times.addView(elapsed,new LinearLayout.LayoutParams(0,-2,1));duration.setGravity(Gravity.RIGHT);times.addView(duration,new LinearLayout.LayoutParams(0,-2,1));page.addView(times);
        LinearLayout controls=new LinearLayout(this);controls.setGravity(Gravity.CENTER);controls.setPadding(0,dp(18),0,dp(18));
        Button prev=new Button(this);styleButton(prev,"|◀");prev.setTextSize(20);controls.addView(prev,new LinearLayout.LayoutParams(0,dp(62),1));
        final Button play=new Button(this);styleButton(play,prepared&&player!=null&&player.isPlaying()?"Ⅱ":"▶");play.setTextSize(25);play.setBackground(shape(0xff0b8878,28));controls.addView(play,new LinearLayout.LayoutParams(0,dp(62),1.3f));
        Button next=new Button(this);styleButton(next,"▶|");next.setTextSize(20);controls.addView(next,new LinearLayout.LayoutParams(0,dp(62),1));page.addView(controls);
        page.addView(text("VOLUME",10,0xff9ca3af));SeekBar volume=new SeekBar(this);volume.setMax(100);volume.setProgress(70);page.addView(volume);
        Button queue=new Button(this);styleButton(queue,"QUEUE");LinearLayout.LayoutParams qlp=new LinearLayout.LayoutParams(-1,dp(44));qlp.topMargin=dp(10);page.addView(queue,qlp);
        d.setContentView(page);d.show();d.getWindow().setLayout(-1,-1);
        close.setOnClickListener(new View.OnClickListener(){public void onClick(View v){d.dismiss();}});
        like.setOnClickListener(new View.OnClickListener(){public void onClick(View v){favorite=!favorite;like.setText(favorite?"♥":"♡");}});
        more.setOnClickListener(new View.OnClickListener(){public void onClick(View v){
            android.widget.PopupMenu m=new android.widget.PopupMenu(MainActivity.this,more);
            if(showingOnline)m.getMenu().add("Download to phone");
            m.getMenu().add(favorite?"Remove from favorites":"Add to favorites");
            m.setOnMenuItemClickListener(new android.widget.PopupMenu.OnMenuItemClickListener(){public boolean onMenuItemClick(android.view.MenuItem item){
                if(item.getTitle().toString().equals("Download to phone"))downloadSelectedOnline();else{favorite=!favorite;like.setText(favorite?"♥":"♡");}return true;
            }});m.show();
        }});
        play.setOnClickListener(new View.OnClickListener(){public void onClick(View v){toggle();play.setText(player!=null&&prepared&&player.isPlaying()?"Ⅱ":"▶");}});
        prev.setOnClickListener(new View.OnClickListener(){public void onClick(View v){if(showingOnline){if(onlineCurrent>0)playOnline(onlineCurrent-1);}else if(localCurrent>0)playLocal(localCurrent-1);}});
        next.setOnClickListener(new View.OnClickListener(){public void onClick(View v){if(showingOnline){if(onlineCurrent+1<onlineSongs.size())playOnline(onlineCurrent+1);}else if(localCurrent+1<localSongs.size())playLocal(localCurrent+1);}});
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){public void onProgressChanged(SeekBar b,int p,boolean u){}public void onStartTrackingTouch(SeekBar b){}public void onStopTrackingTouch(SeekBar b){if(player!=null&&prepared)player.seekTo((int)(player.getDuration()*b.getProgress()/1000f));}});
        volume.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){public void onProgressChanged(SeekBar b,int p,boolean u){if(player!=null)player.setVolume(p/100f,p/100f);}public void onStartTrackingTouch(SeekBar b){}public void onStopTrackingTouch(SeekBar b){}});
        queue.setOnClickListener(new View.OnClickListener(){public void onClick(View v){Toast.makeText(MainActivity.this,"Queue view is planned for a later update.",Toast.LENGTH_SHORT).show();}});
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