package com.music.kitchordlegacy;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.database.Cursor;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.media.AudioManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.provider.MediaStore;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** The screens. Playback lives in {@link Player}, so music continues when this closes. */
public class MainActivity extends Activity implements Player.Listener {
    private static final int BG = 0xff0e1116, SURFACE = 0xff1a2027, PRESSED = 0xff27313a,
            ACCENT = 0xff2dd4a8, TEXT = 0xfff2f5f7, DIM = 0xff8d9aa5;
    private static final int LIBRARY = 0, DISCOVER = 1, SAVED = 2;
    private static final int REQUEST_STORAGE = 41;

    // Kept across screen re-creation.
    private static int tab = LIBRARY;
    private static final ArrayList<Track> results = new ArrayList<Track>();
    private static String searchStatus = "Search for a song or artist";
    private static int searchNumber;
    private static boolean typing; // showing search suggestions
    private static final ArrayList<String> suggestions = new ArrayList<String>();
    private static Store.Playlist opened;

    private final ArrayList<Track> local = new ArrayList<Track>();
    private final ArrayList<Object> rows = new ArrayList<Object>(); // Track, or String section title
    private final Handler ui = new Handler();
    private Player player;
    private Art art;

    private final TextView[] tabs = new TextView[3];
    private EditText search;
    private TextView empty;
    private BaseAdapter adapter;
    private ListView list;
    private boolean settingText;
    private int suggestNumber;

    private View upNext, nextBar;
    private BaseAdapter upAdapter;
    private ListView upList;
    private final ArrayList<Track> upTracks = new ArrayList<Track>();
    private CheckBox autoplay;
    private TextView nextTitle, upStatus;
    private ImageView nextArt;

    private View mini, miniProgress, full;
    private ImageView miniArt, miniPlay, fullArt, fullPlay, fullLike, fullShuffle, fullRepeat, fullSave;
    private TextView miniTitle, miniSub, fullTitle, fullArtist, fullStatus, elapsed, total;
    private SeekBar seek;
    private boolean seeking;

    private final Runnable tick = new Runnable() {
        public void run() {
            showProgress();
            ui.postDelayed(this, 500);
        }
    };

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        setVolumeControlStream(AudioManager.STREAM_MUSIC);
        player = Player.get(this);
        art = new Art(this);
        build();
        if (Build.VERSION.SDK_INT >= 23 && checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[]{Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE}, REQUEST_STORAGE);
    }

    @Override public void onRequestPermissionsResult(int request, String[] p, int[] granted) {
        loadLocal();
        refresh();
    }

    @Override protected void onResume() {
        super.onResume();
        player.listener = this;
        loadLocal();
        refresh();
        onPlayerChanged();
        tick.run();
    }

    @Override protected void onPause() {
        super.onPause();
        player.listener = null;
        player.saveSession();
        ui.removeCallbacks(tick); // no screen updates in the background: saves battery
    }

    @Override public void onBackPressed() {
        if (upNext.getVisibility() == View.VISIBLE) upNext.setVisibility(View.GONE);
        else if (full.getVisibility() == View.VISIBLE) full.setVisibility(View.GONE);
        else if (typing) {
            typing = false;
            hideKeyboard();
            refresh();
        } else if (tab == SAVED && opened != null) {
            opened = null;
            refresh();
        } else moveTaskToBack(true);
    }

    // ---- building blocks ----

    private int dp(float v) { return (int) (v * getResources().getDisplayMetrics().density + 0.5f); }

    private static GradientDrawable round(int color, float radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(radius);
        return d;
    }

    private Drawable pressable(int normal, float radius) {
        StateListDrawable d = new StateListDrawable();
        d.addState(new int[]{android.R.attr.state_pressed}, round(PRESSED, radius));
        d.addState(new int[]{}, round(normal, radius));
        return d;
    }

    private TextView label(float sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        if (bold) t.setTypeface(null, 1);
        return t;
    }

    private ImageView button(int icon, int color, float scale, String description, final Runnable action) {
        ImageView v = new ImageView(this);
        v.setImageDrawable(new Icon(icon, color, scale));
        v.setScaleType(ImageView.ScaleType.FIT_XY);
        v.setBackground(pressable(0, dp(32)));
        v.setContentDescription(description);
        v.setClickable(true);
        v.setOnClickListener(new View.OnClickListener() { public void onClick(View x) { action.run(); } });
        return v;
    }

    private ImageView cover(float radius) {
        ImageView v = new ImageView(this);
        GradientDrawable back = round(SURFACE, radius);
        Drawable note = new Icon(Icon.NOTE, DIM, 0.45f);
        v.setBackground(new android.graphics.drawable.LayerDrawable(new Drawable[]{back, note}));
        v.setScaleType(ImageView.ScaleType.FIT_CENTER);
        return v;
    }

    private static LinearLayout.LayoutParams size(int w, int h) { return new LinearLayout.LayoutParams(w, h); }
    private static LinearLayout.LayoutParams weighted(int w, int h) { return new LinearLayout.LayoutParams(w, h, 1); }

    private LinearLayout column() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    private LinearLayout row() {
        LinearLayout l = new LinearLayout(this);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    // ---- main screen ----

    private void build() {
        FrameLayout root = new FrameLayout(this);
        LinearLayout main = column();
        root.addView(main);
        root.setBackgroundColor(BG);
        root.setFocusableInTouchMode(true); // stops the search box grabbing focus at start

        TextView brand = label(22, TEXT, true);
        brand.setText("KitChord");
        brand.setGravity(Gravity.CENTER_VERTICAL);
        brand.setPadding(dp(16), 0, 0, 0);
        LinearLayout header = row();
        header.addView(brand, weighted(0, dp(48)));
        header.addView(button(Icon.GEAR, DIM, 0.45f, "Settings", new Runnable() { public void run() { settings(); } }),
                size(dp(52), dp(48)));
        main.addView(header);

        search = new EditText(this);
        search.setSingleLine(true);
        search.setTextSize(15);
        search.setTextColor(TEXT);
        search.setHintTextColor(DIM);
        search.setImeOptions(EditorInfo.IME_ACTION_SEARCH | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        search.setBackground(round(SURFACE, dp(22)));
        search.setPadding(dp(18), 0, dp(18), 0);
        LinearLayout.LayoutParams lp = size(-1, dp(44));
        lp.setMargins(dp(12), 0, dp(12), dp(4));
        main.addView(search, lp);

        LinearLayout bar = row();
        String[] names = {"Library", "Discover", "Saved"};
        for (int i = 0; i < 3; i++) {
            final int n = i;
            tabs[i] = label(14, DIM, true);
            tabs[i].setText(names[i]);
            tabs[i].setGravity(Gravity.CENTER);
            tabs[i].setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    tab = n;
                    typing = false;
                    opened = null;
                    hideKeyboard();
                    setSearch("");
                    refresh();
                    list.setSelection(0);
                }
            });
            bar.addView(tabs[i], weighted(0, dp(44)));
        }
        main.addView(bar);

        FrameLayout content = new FrameLayout(this);
        list = new ListView(this);
        list.setDivider(new ColorDrawable(0));
        list.setDividerHeight(0);
        list.setCacheColorHint(BG);
        list.setSelector(new ColorDrawable(0));
        list.setVerticalScrollBarEnabled(false);
        adapter = new Rows();
        list.setAdapter(adapter);
        content.addView(list);
        empty = new TextView(this);
        empty.setTextColor(DIM);
        empty.setTextSize(14);
        empty.setGravity(Gravity.CENTER);
        empty.setPadding(dp(32), 0, dp(32), 0);
        content.addView(empty);
        main.addView(content, weighted(-1, 0));

        buildMini(main);
        full = buildFull();
        full.setVisibility(View.GONE);
        root.addView(full);
        upNext = buildUpNext();
        upNext.setVisibility(View.GONE);
        root.addView(upNext);
        setContentView(root);

        list.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            public void onItemClick(AdapterView<?> a, View v, int p, long id) {
                if (rows.get(p) instanceof Entry) ((Entry) rows.get(p)).tap.run();
                else playRow(p);
            }
        });
        list.setOnItemLongClickListener(new AdapterView.OnItemLongClickListener() {
            public boolean onItemLongClick(AdapterView<?> a, View v, int p, long id) {
                Object row = rows.get(p);
                if (row instanceof Track) menu((Track) row);
                else if (row instanceof Entry && ((Entry) row).hold != null) ((Entry) row).hold.run();
                return true;
            }
        });
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            public void onTextChanged(CharSequence s, int a, int b, int c) {
                if (settingText) return;
                if (tab == DISCOVER) {
                    typing = true;
                    askSuggestions();
                }
                refresh();
            }
            public void afterTextChanged(Editable s) { }
        });
        search.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            public void onFocusChange(View v, boolean focused) { if (focused) startTyping(); }
        });
        search.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { startTyping(); }
        });
        search.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            public boolean onEditorAction(TextView v, int action, KeyEvent event) {
                if (event != null && event.getAction() != KeyEvent.ACTION_DOWN) return true;
                String q = v.getText().toString().trim();
                if (tab == DISCOVER && q.length() > 0) submit(q);
                else hideKeyboard();
                return true;
            }
        });
    }

    // ---- search as you type ----

    private void setSearch(String text) {
        settingText = true;
        search.setText(text);
        search.setSelection(search.length());
        settingText = false;
    }

    private void startTyping() {
        if (tab != DISCOVER || typing) return;
        typing = true;
        askSuggestions();
        refresh();
    }

    private final Runnable suggestLater = new Runnable() {
        public void run() {
            final String q = search.getText().toString().trim();
            if (q.length() == 0) return;
            final int number = suggestNumber;
            new Thread() {
                @Override public void run() {
                    final ArrayList<String> found = Api.suggest(q);
                    ui.post(new Runnable() {
                        public void run() {
                            if (number != suggestNumber) return; // typed on since
                            suggestions.clear();
                            suggestions.addAll(found);
                            if (typing) refresh();
                        }
                    });
                }
            }.start();
        }
    };

    /** Waits for a short pause in typing before asking. */
    private void askSuggestions() {
        suggestNumber++;
        ui.removeCallbacks(suggestLater);
        if (search.getText().toString().trim().length() == 0) suggestions.clear();
        else ui.postDelayed(suggestLater, 300);
    }

    private void submit(String q) {
        setSearch(q);
        typing = false;
        suggestNumber++;
        ui.removeCallbacks(suggestLater);
        hideKeyboard();
        player.store.searched(q);
        searchOnline(q);
    }

    private void buildMini(LinearLayout main) {
        LinearLayout box = column();
        box.setBackgroundColor(SURFACE);
        FrameLayout track = new FrameLayout(this);
        miniProgress = new View(this);
        miniProgress.setBackgroundColor(ACCENT);
        miniProgress.setPivotX(0);
        miniProgress.setScaleX(0);
        track.addView(miniProgress);
        box.addView(track, size(-1, dp(2)));

        LinearLayout line = row();
        line.setPadding(dp(12), dp(8), dp(6), dp(8));
        miniArt = cover(dp(6));
        line.addView(miniArt, size(dp(48), dp(48)));
        LinearLayout words = column();
        words.setPadding(dp(12), 0, dp(8), 0);
        miniTitle = label(14, TEXT, true);
        miniSub = label(12, DIM, false);
        words.addView(miniTitle);
        words.addView(miniSub);
        line.addView(words, weighted(0, -2));
        miniPlay = button(Icon.PLAY, TEXT, 0.55f, "Play or pause", new Runnable() { public void run() { player.toggle(); } });
        line.addView(miniPlay, size(dp(48), dp(48)));
        line.addView(button(Icon.NEXT, TEXT, 0.55f, "Next", new Runnable() { public void run() { player.next(); } }), size(dp(48), dp(48)));
        box.addView(line);
        box.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                hideKeyboard();
                full.setVisibility(View.VISIBLE);
                onPlayerChanged();
            }
        });
        mini = box;
        main.addView(box);
    }

    private View buildFull() {
        LinearLayout page = column();
        page.setBackgroundColor(BG);
        page.setClickable(true); // don't pass touches to the list behind
        page.setPadding(dp(20), dp(4), dp(20), dp(12));

        LinearLayout top = row();
        top.addView(button(Icon.DOWN, TEXT, 0.55f, "Close player", new Runnable() {
            public void run() { full.setVisibility(View.GONE); }
        }), size(dp(48), dp(48)));
        top.addView(new View(this), size(dp(48), dp(1))); // keeps the status text centred
        fullStatus = label(12, DIM, true);
        fullStatus.setGravity(Gravity.CENTER);
        top.addView(fullStatus, weighted(0, -2));
        top.addView(button(Icon.TIMER, TEXT, 0.55f, "Sleep timer", new Runnable() { public void run() { sleepDialog(); } }), size(dp(48), dp(48)));
        top.addView(button(Icon.QUEUE, TEXT, 0.55f, "Up next", new Runnable() { public void run() { showUpNext(); } }), size(dp(48), dp(48)));
        page.addView(top);

        fullArt = cover(dp(12));
        fullArt.setBackgroundColor(BG);
        LinearLayout.LayoutParams lp = weighted(-1, 0);
        lp.setMargins(0, dp(12), 0, dp(16));
        page.addView(fullArt, lp);

        LinearLayout info = row();
        LinearLayout words = column();
        fullTitle = label(20, TEXT, true);
        fullTitle.setSingleLine(false);
        fullTitle.setMaxLines(2);
        fullArtist = label(15, DIM, false);
        words.addView(fullTitle);
        words.addView(fullArtist);
        info.addView(words, weighted(0, -2));
        fullLike = button(Icon.HEART, TEXT, 0.55f, "Favorite", new Runnable() {
            public void run() {
                if (player.current() == null) return;
                player.store.toggleFavorite(player.current());
                onPlayerChanged();
                refresh();
            }
        });
        info.addView(fullLike, size(dp(48), dp(48)));
        fullSave = button(Icon.SAVE, TEXT, 0.55f, "Save to phone", new Runnable() {
            public void run() { if (player.current() != null) player.save(player.current()); }
        });
        info.addView(fullSave, size(dp(48), dp(48)));
        page.addView(info);

        seek = new SeekBar(this);
        seek.setMax(1000);
        seek.getProgressDrawable().setColorFilter(ACCENT, android.graphics.PorterDuff.Mode.SRC_IN);
        if (Build.VERSION.SDK_INT >= 21) seek.setThumbTintList(ColorStateList.valueOf(ACCENT));
        else seek.setThumb(thumb());
        seek.setPadding(dp(8), dp(10), dp(8), dp(10));
        lp = size(-1, -2);
        lp.topMargin = dp(10);
        page.addView(seek, lp);
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar s, int p, boolean user) {
                if (user) elapsed.setText(Track.time((int) (player.duration() * (long) p / 1000000)));
            }
            public void onStartTrackingTouch(SeekBar s) { seeking = true; }
            public void onStopTrackingTouch(SeekBar s) {
                seeking = false;
                player.seek((int) (player.duration() * (long) s.getProgress() / 1000));
            }
        });

        LinearLayout times = row();
        times.setPadding(dp(8), 0, dp(8), 0);
        elapsed = label(12, DIM, false);
        total = label(12, DIM, false);
        total.setGravity(Gravity.RIGHT);
        times.addView(elapsed, weighted(0, -2));
        times.addView(total, weighted(0, -2));
        page.addView(times);

        LinearLayout controls = row();
        controls.setGravity(Gravity.CENTER);
        fullShuffle = button(Icon.SHUFFLE, DIM, 0.5f, "Shuffle", new Runnable() {
            public void run() { player.setShuffle(!player.queue.shuffle); }
        });
        fullRepeat = button(Icon.REPEAT, DIM, 0.5f, "Repeat", new Runnable() {
            public void run() {
                player.repeat = (player.repeat + 1) % 3;
                onPlayerChanged();
            }
        });
        ImageView previous = button(Icon.PREV, TEXT, 0.6f, "Previous", new Runnable() { public void run() { player.previous(); } });
        ImageView next = button(Icon.NEXT, TEXT, 0.6f, "Next", new Runnable() { public void run() { player.next(); } });
        fullPlay = button(Icon.PLAY, BG, 0.45f, "Play or pause", new Runnable() { public void run() { player.toggle(); } });
        fullPlay.setBackground(round(ACCENT, dp(36)));
        View[] parts = {fullShuffle, previous, fullPlay, next, fullRepeat};
        for (int i = 0; i < parts.length; i++) {
            int d = i == 2 ? dp(72) : dp(52);
            controls.addView(parts[i], size(d, d));
            if (i < parts.length - 1) controls.addView(new View(this), weighted(0, 1));
        }
        lp = size(-1, -2);
        lp.topMargin = dp(10);
        page.addView(controls, lp);

        LinearLayout bar = row();
        bar.setBackground(pressable(SURFACE, dp(10)));
        bar.setPadding(dp(8), dp(6), dp(8), dp(6));
        nextArt = cover(dp(6));
        bar.addView(nextArt, size(dp(40), dp(40)));
        LinearLayout nextWords = column();
        nextWords.setPadding(dp(12), 0, 0, 0);
        TextView caption = label(11, ACCENT, true);
        caption.setText("UP NEXT");
        nextTitle = label(13, TEXT, false);
        nextWords.addView(caption);
        nextWords.addView(nextTitle);
        bar.addView(nextWords, weighted(0, -2));
        bar.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { showUpNext(); } });
        nextBar = bar;
        lp = size(-1, -2);
        lp.topMargin = dp(10);
        page.addView(bar, lp);
        return page;
    }

    private Drawable thumb() {
        GradientDrawable d = round(ACCENT, dp(8));
        d.setShape(GradientDrawable.OVAL);
        d.setSize(dp(16), dp(16));
        return d;
    }

    // ---- rows ----

    /** A row that is not a song: a suggestion, a playlist or an action. */
    private static final class Entry {
        final int icon;
        final String title, sub;
        final Runnable tap;
        Runnable hold, side; // long press, and the button at the right
        int sideIcon;
        Entry(int icon, String title, String sub, Runnable tap) {
            this.icon = icon;
            this.title = title;
            this.sub = sub;
            this.tap = tap;
        }
    }

    private final class Holder {
        LinearLayout box;
        ImageView art, side;
        TextView title, sub;
        Drawable coverBack, plainBack;
    }

    private Holder holder(View view) {
        if (view != null) return (Holder) view.getTag();
        Holder h = new Holder();
        h.box = row();
        h.box.setPadding(dp(12), dp(7), dp(4), dp(7));
        h.art = cover(dp(6));
        h.coverBack = h.art.getBackground();
        h.plainBack = round(SURFACE, dp(6));
        h.box.addView(h.art, size(dp(52), dp(52)));
        LinearLayout words = column();
        words.setPadding(dp(12), 0, dp(4), 0);
        h.title = label(15, TEXT, false);
        h.sub = label(12, DIM, false);
        h.sub.setPadding(0, dp(3), 0, 0);
        words.addView(h.title);
        words.addView(h.sub);
        h.box.addView(words, weighted(0, -2));
        h.side = button(Icon.MORE, DIM, 0.45f, "More options", new Runnable() { public void run() { } });
        h.side.setFocusable(false); // lets the row itself stay clickable
        h.box.addView(h.side, size(dp(44), dp(52)));
        h.box.setTag(h);
        return h;
    }

    private void bindSong(Holder h, Track t, boolean active, String sub, final Runnable more) {
        h.art.setBackground(h.coverBack);
        art.show(h.art, t, dp(52));
        h.title.setText(t.title);
        h.title.setTextColor(active ? ACCENT : TEXT);
        h.sub.setVisibility(View.VISIBLE);
        h.sub.setText(player.isCached(t) ? "✓  " + sub : sub);
        h.box.setBackground(pressable(active ? SURFACE : BG, 0));
        h.side.setVisibility(View.VISIBLE);
        h.side.setImageDrawable(new Icon(Icon.MORE, DIM, 0.45f));
        h.side.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { more.run(); } });
    }

    private final class Rows extends BaseAdapter {
        public int getCount() { return rows.size(); }
        public Object getItem(int p) { return rows.get(p); }
        public long getItemId(int p) { return p; }
        @Override public int getViewTypeCount() { return 2; }
        @Override public int getItemViewType(int p) { return rows.get(p) instanceof String ? 1 : 0; }
        @Override public boolean areAllItemsEnabled() { return false; }
        @Override public boolean isEnabled(int p) { return !(rows.get(p) instanceof String); }

        public View getView(int p, View view, ViewGroup parent) {
            Object item = rows.get(p);
            if (item instanceof String) {
                TextView h = (TextView) view;
                if (h == null) {
                    h = label(12, ACCENT, true);
                    h.setPadding(dp(16), dp(16), dp(16), dp(6));
                }
                h.setText((String) item);
                return h;
            }
            Holder h = holder(view);
            if (item instanceof Track) {
                final Track t = (Track) item;
                boolean active = player.current() != null && player.current().key().equals(t.key());
                bindSong(h, t, active, t.subtitle(), new Runnable() { public void run() { menu(t); } });
                return h.box;
            }
            final Entry e = (Entry) item;
            h.art.setTag(null);
            h.art.setBackground(h.plainBack);
            h.art.setImageDrawable(new Icon(e.icon, DIM, 0.45f));
            h.title.setText(e.title);
            h.title.setTextColor(TEXT);
            h.sub.setVisibility(e.sub == null ? View.GONE : View.VISIBLE);
            h.sub.setText(e.sub);
            h.box.setBackground(pressable(BG, 0));
            h.side.setVisibility(e.side == null ? View.INVISIBLE : View.VISIBLE);
            if (e.side != null) h.side.setImageDrawable(new Icon(e.sideIcon, DIM, 0.45f));
            h.side.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) { if (e.side != null) e.side.run(); }
            });
            return h.box;
        }
    }

    private void refresh() {
        for (int i = 0; i < 3; i++) {
            tabs[i].setTextColor(i == tab ? TEXT : DIM);
            android.graphics.drawable.LayerDrawable under =
                    new android.graphics.drawable.LayerDrawable(new Drawable[]{round(ACCENT, dp(2))});
            under.setLayerInset(0, dp(32), dp(41), dp(32), 0);
            tabs[i].setBackground(i == tab ? under : null);
        }
        search.setHint(tab == DISCOVER ? "Search YouTube" : tab == LIBRARY ? "Filter your music" : "Filter saved songs");
        String filter = tab == DISCOVER ? "" : search.getText().toString().trim().toLowerCase(Locale.getDefault());
        rows.clear();
        String note = "";
        if (tab == LIBRARY) {
            add(null, local, filter);
            note = filter.length() > 0 ? "No match" : "No music on this phone yet.\nTry Discover.";
        } else if (tab == DISCOVER) {
            if (typing) addSuggestions();
            else rows.addAll(results);
            note = typing ? "Type a song or artist" : searchStatus;
        } else if (opened != null && player.store.playlists.contains(opened)) {
            addPlaylist(filter);
        } else {
            opened = null;
            addSaved(filter);
        }
        empty.setText(note);
        empty.setVisibility(rows.isEmpty() ? View.VISIBLE : View.GONE);
        adapter.notifyDataSetChanged();
    }

    private void addSuggestions() {
        String typed = search.getText().toString().trim();
        ArrayList<String> words = new ArrayList<String>();
        if (typed.length() == 0) words.addAll(player.store.searches);
        else {
            words.add(typed);
            for (String s : suggestions) if (!s.equalsIgnoreCase(typed)) words.add(s);
        }
        for (final String word : words) {
            final boolean old = typed.length() == 0;
            Entry e = new Entry(old ? Icon.HISTORY : Icon.SEARCH, word, null, new Runnable() {
                public void run() { submit(word); }
            });
            e.sideIcon = Icon.FILL;
            e.side = new Runnable() {
                public void run() {
                    setSearch(word + " ");
                    askSuggestions();
                    refresh();
                }
            };
            if (old) e.hold = new Runnable() {
                public void run() {
                    player.store.forgetSearch(word);
                    refresh();
                    toast("Removed from recent searches");
                }
            };
            rows.add(e);
        }
    }

    private void addSaved(String filter) {
        rows.add("PLAYLISTS");
        for (final Store.Playlist pl : player.store.playlists) {
            if (!pl.name.toLowerCase(Locale.getDefault()).contains(filter)) continue;
            Entry e = new Entry(Icon.LIST, pl.name, count(pl.tracks.size()), new Runnable() {
                public void run() {
                    opened = pl;
                    hideKeyboard();
                    setSearch("");
                    refresh();
                    list.setSelection(0);
                }
            });
            e.hold = e.side = new Runnable() { public void run() { playlistMenu(pl); } };
            e.sideIcon = Icon.MORE;
            rows.add(e);
        }
        rows.add(new Entry(Icon.PLUS, "New playlist", null, new Runnable() {
            public void run() { newPlaylist(new ArrayList<Track>()); }
        }));
        add("FAVORITES", player.store.favorites, filter);
        add("RECENTLY PLAYED", player.store.recent, filter);
    }

    private void addPlaylist(String filter) {
        final Store.Playlist pl = opened;
        rows.add(new Entry(Icon.PREV, "Back to Saved", null, new Runnable() {
            public void run() {
                opened = null;
                setSearch("");
                refresh();
            }
        }));
        rows.add(pl.name.toUpperCase(Locale.getDefault()) + "  ·  " + count(pl.tracks.size()));
        if (pl.tracks.isEmpty()) {
            rows.add(new Entry(Icon.PLUS, "No songs yet", "Use ⋮ on any song, then Add to playlist", new Runnable() {
                public void run() { }
            }));
            return;
        }
        rows.add(new Entry(Icon.PLAY, "Play all", null, new Runnable() {
            public void run() { playList(pl.tracks, false); }
        }));
        rows.add(new Entry(Icon.SHUFFLE, "Shuffle play", null, new Runnable() {
            public void run() { playList(pl.tracks, true); }
        }));
        rows.add(new Entry(Icon.SAVE, "Download all", "Save this playlist for offline listening", new Runnable() {
            public void run() { player.save(pl.tracks); }
        }));
        add(null, pl.tracks, filter);
    }

    private static String count(int n) { return n == 1 ? "1 song" : n + " songs"; }

    private void add(String header, List<Track> tracks, String filter) {
        boolean first = true;
        for (Track t : tracks) {
            if (filter.length() > 0 && !(t.title + " " + t.artist).toLowerCase(Locale.getDefault()).contains(filter)) continue;
            if (first && header != null) rows.add(header);
            first = false;
            rows.add(t);
        }
    }

    // ---- playing and menus ----

    private void playList(List<Track> tracks, boolean shuffled) {
        if (tracks.isEmpty()) return;
        player.queue.shuffle = shuffled;
        int start = shuffled ? new java.util.Random().nextInt(tracks.size()) : 0;
        player.play(new ArrayList<Track>(tracks), start);
    }

    /** The tapped song and the other songs of its section become the queue. */
    private void playRow(int p) {
        if (p < 0 || p >= rows.size() || !(rows.get(p) instanceof Track)) return;
        hideKeyboard();
        if (tab == DISCOVER && player.store.autoplay()) {
            // Search results are mostly versions of one song: queue just the tapped one.
            player.play(new ArrayList<Track>(java.util.Collections.singletonList((Track) rows.get(p))), 0);
            return;
        }
        int from = p;
        while (from > 0 && rows.get(from - 1) instanceof Track) from--;
        ArrayList<Track> songs = new ArrayList<Track>();
        for (int i = from; i < rows.size() && rows.get(i) instanceof Track; i++) songs.add((Track) rows.get(i));
        player.play(songs, p - from);
    }

    private AlertDialog.Builder dialog(String title) {
        return new AlertDialog.Builder(this, AlertDialog.THEME_HOLO_DARK).setTitle(title);
    }

    /** A list of choices, each with what it does. */
    private void choose(String title, final ArrayList<String> names, final ArrayList<Runnable> actions) {
        dialog(title).setItems(names.toArray(new String[0]), new DialogInterface.OnClickListener() {
            public void onClick(DialogInterface d, int which) { actions.get(which).run(); }
        }).show();
    }

    private static void option(ArrayList<String> names, ArrayList<Runnable> actions, String name, Runnable action) {
        names.add(name);
        actions.add(action);
    }

    private void menu(final Track t) {
        ArrayList<String> names = new ArrayList<String>();
        ArrayList<Runnable> actions = new ArrayList<Runnable>();
        option(names, actions, "Play", new Runnable() { public void run() {
            for (int i = 0; i < rows.size(); i++)
                if (rows.get(i) instanceof Track && ((Track) rows.get(i)).key().equals(t.key())) {
                    playRow(i);
                    return;
                }
        } });
        option(names, actions, "Play next", new Runnable() { public void run() { player.playNext(t); } });
        option(names, actions, "Add to queue", new Runnable() { public void run() { player.addToQueue(t); } });
        commonOptions(t, names, actions);
        final Store.Playlist pl = tab == SAVED ? opened : null;
        final int at = pl == null ? -1 : pl.tracks.indexOf(t);
        if (at >= 0) {
            if (at > 0) option(names, actions, "Move up", new Runnable() { public void run() { reorder(pl, at, at - 1); } });
            if (at < pl.tracks.size() - 1)
                option(names, actions, "Move down", new Runnable() { public void run() { reorder(pl, at, at + 1); } });
            option(names, actions, "Remove from playlist", new Runnable() {
                public void run() {
                    pl.tracks.remove(t);
                    player.store.savePlaylists();
                    refresh();
                }
            });
        }
        choose(t.title, names, actions);
    }

    private void commonOptions(final Track t, ArrayList<String> names, ArrayList<Runnable> actions) {
        option(names, actions, "Add to playlist…", new Runnable() {
            public void run() { addToPlaylist(java.util.Collections.singletonList(t)); }
        });
        option(names, actions, player.store.isFavorite(t) ? "Remove from favorites" : "Add to favorites", new Runnable() {
            public void run() {
                player.store.toggleFavorite(t);
                refresh();
                onPlayerChanged();
            }
        });
        if (!t.local) option(names, actions, "Save to phone", new Runnable() { public void run() { player.save(t); } });
    }

    private void reorder(Store.Playlist pl, int from, int to) {
        pl.tracks.add(to, pl.tracks.remove(from));
        player.store.savePlaylists();
        refresh();
    }

    private void addToPlaylist(final List<Track> songs) {
        ArrayList<String> names = new ArrayList<String>();
        ArrayList<Runnable> actions = new ArrayList<Runnable>();
        option(names, actions, "+ New playlist", new Runnable() { public void run() { newPlaylist(songs); } });
        for (final Store.Playlist pl : player.store.playlists)
            option(names, actions, pl.name, new Runnable() { public void run() { addAll(pl, songs); } });
        choose("Add to playlist", names, actions);
    }

    private void addAll(Store.Playlist pl, List<Track> songs) {
        int added = 0;
        for (Track t : songs) if (player.store.addTo(pl, t)) added++;
        toast(added == 0 ? "Already in " + pl.name : "Added " + count(added) + " to " + pl.name);
        refresh();
    }

    private interface Named { void name(String name); }

    private void askName(String title, String current, final Named then) {
        askText(title, current, "Playlist name", new Named() {
            public void name(String name) { then.name(name.length() > 0 ? name : "My playlist"); }
        });
    }

    private void askText(String title, String current, String hint, final Named then) {
        final EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setText(current);
        input.setSelection(input.length());
        input.setTextColor(TEXT);
        input.setHint(hint);
        input.setHintTextColor(DIM);
        AlertDialog d = dialog(title).setView(input).setNegativeButton("Cancel", null)
                .setPositiveButton("OK", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface x, int which) {
                        then.name(input.getText().toString().trim());
                    }
                }).create();
        d.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
        d.show();
    }

    private void newPlaylist(final List<Track> songs) {
        askName("New playlist", "", new Named() {
            public void name(String name) {
                Store.Playlist pl = player.store.create(name);
                if (songs.isEmpty()) refresh(); else addAll(pl, songs);
            }
        });
    }

    private void playlistMenu(final Store.Playlist pl) {
        ArrayList<String> names = new ArrayList<String>();
        ArrayList<Runnable> actions = new ArrayList<Runnable>();
        option(names, actions, "Play", new Runnable() { public void run() { playList(pl.tracks, false); } });
        option(names, actions, "Shuffle play", new Runnable() { public void run() { playList(pl.tracks, true); } });
        option(names, actions, "Download all", new Runnable() { public void run() { player.save(pl.tracks); } });
        option(names, actions, "Rename", new Runnable() {
            public void run() {
                askName("Rename playlist", pl.name, new Named() {
                    public void name(String name) {
                        pl.name = name;
                        player.store.savePlaylists();
                        refresh();
                    }
                });
            }
        });
        option(names, actions, "Delete", new Runnable() {
            public void run() {
                dialog("Delete “" + pl.name + "”?").setNegativeButton("Cancel", null)
                        .setPositiveButton("Delete", new DialogInterface.OnClickListener() {
                            public void onClick(DialogInterface d, int which) {
                                player.store.delete(pl);
                                refresh();
                            }
                        }).show();
            }
        });
        choose(pl.name, names, actions);
    }

    private void sleepDialog() {
        final int[] minutes = {0, 15, 30, 45, 60, -1};
        dialog("Sleep timer").setItems(new String[]{"Off", "15 minutes", "30 minutes", "45 minutes", "1 hour", "End of this song"},
                new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int which) {
                        player.setSleep(minutes[which]);
                        toast(which == 0 ? "Sleep timer off" : "Sleep timer set");
                    }
                }).show();
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }

    // ---- settings ----

    private void settings() {
        hideKeyboard();
        ArrayList<String> names = new ArrayList<String>();
        ArrayList<Runnable> actions = new ArrayList<Runnable>();
        option(names, actions, "Music servers", new Runnable() { public void run() { serverList(); } });
        option(names, actions, "Data saver: " + (player.store.dataSaver() ? "ON" : "OFF"), new Runnable() {
            public void run() {
                player.store.setDataSaver(!player.store.dataSaver());
                player.applySettings();
                toast(player.store.dataSaver() ? "On mobile data, new covers won't download" : "Data saver off");
            }
        });
        option(names, actions, "Back up playlists and favorites", new Runnable() {
            public void run() { message("Backup", player.backup()); }
        });
        option(names, actions, "Restore backup", new Runnable() {
            public void run() {
                dialog("Restore backup?").setMessage("This replaces your current playlists, favorites and server list.")
                        .setNegativeButton("Cancel", null)
                        .setPositiveButton("Restore", new DialogInterface.OnClickListener() {
                            public void onClick(DialogInterface d, int which) {
                                opened = null;
                                message("Restore", player.restore());
                                refresh();
                            }
                        }).show();
            }
        });
        if (player.saveText() != null)
            option(names, actions, "Stop downloads", new Runnable() { public void run() { player.stopSaving(); } });
        choose("Settings", names, actions);
    }

    private void message(String title, String text) {
        dialog(title).setMessage(text).setPositiveButton("OK", null).show();
    }

    private ArrayList<String> servers() {
        ArrayList<String> list = player.store.servers();
        if (list.isEmpty()) list.addAll(java.util.Arrays.asList(Api.DEFAULTS));
        return list;
    }

    private void saveServers(List<String> list) {
        player.store.setServers(list);
        player.applySettings();
    }

    private void serverList() {
        final ArrayList<String> list = servers();
        ArrayList<String> names = new ArrayList<String>();
        ArrayList<Runnable> actions = new ArrayList<Runnable>();
        for (int i = 0; i < list.size(); i++) {
            final int at = i;
            option(names, actions, list.get(i).replace("https://", ""), new Runnable() {
                public void run() { serverMenu(at); }
            });
        }
        option(names, actions, "+ Add server", new Runnable() { public void run() { editServer(-1); } });
        option(names, actions, "Test all servers", new Runnable() { public void run() { testServers(); } });
        option(names, actions, "Reset to built-in list", new Runnable() {
            public void run() {
                saveServers(new ArrayList<String>());
                serverList();
            }
        });
        choose("Music servers (Invidious)", names, actions);
    }

    private void serverMenu(final int at) {
        final ArrayList<String> list = servers();
        ArrayList<String> names = new ArrayList<String>();
        ArrayList<Runnable> actions = new ArrayList<Runnable>();
        if (at > 0) option(names, actions, "Try this one first", new Runnable() {
            public void run() {
                list.add(0, list.remove(at));
                saveServers(list);
                serverList();
            }
        });
        option(names, actions, "Edit", new Runnable() { public void run() { editServer(at); } });
        if (list.size() > 1) option(names, actions, "Remove", new Runnable() {
            public void run() {
                list.remove(at);
                saveServers(list);
                serverList();
            }
        });
        choose(list.get(at).replace("https://", ""), names, actions);
    }

    private void editServer(final int at) {
        final ArrayList<String> list = servers();
        askText(at < 0 ? "Add server" : "Edit server", at < 0 ? "" : list.get(at), "server.example.com", new Named() {
            public void name(String typed) {
                String address = Store.address(typed);
                if (address == null) {
                    toast("That isn't a server address");
                    return;
                }
                if (at >= 0) list.set(at, address); else list.add(address);
                saveServers(list);
                serverList();
            }
        });
    }

    private void testServers() {
        final ArrayList<String> list = servers();
        final String[] results = new String[list.size()];
        final AlertDialog d = dialog("Testing servers").setMessage("Please wait…").setPositiveButton("Close", null).create();
        d.show();
        for (int i = 0; i < list.size(); i++) {
            final int at = i;
            new Thread() {
                @Override public void run() {
                    final String result = Api.check(list.get(at));
                    ui.post(new Runnable() {
                        public void run() {
                            results[at] = result;
                            StringBuilder text = new StringBuilder();
                            for (int j = 0; j < results.length; j++)
                                text.append(list.get(j).replace("https://", "")).append('\n')
                                        .append(results[j] == null ? "testing…" : results[j]).append("\n\n");
                            d.setMessage(text.toString().trim());
                        }
                    });
                }
            }.start();
        }
    }

    // ---- up next ----

    private View buildUpNext() {
        LinearLayout page = column();
        page.setBackgroundColor(BG);
        page.setClickable(true);
        LinearLayout top = row();
        top.setPadding(dp(8), dp(4), dp(8), dp(4));
        top.addView(button(Icon.DOWN, TEXT, 0.55f, "Close", new Runnable() {
            public void run() { upNext.setVisibility(View.GONE); }
        }), size(dp(48), dp(48)));
        TextView heading = label(18, TEXT, true);
        heading.setText("Up next");
        heading.setPadding(dp(8), 0, 0, 0);
        top.addView(heading, weighted(0, -2));
        autoplay = new CheckBox(this);
        autoplay.setText("Autoplay");
        autoplay.setTextColor(TEXT);
        autoplay.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { player.setAutoplay(autoplay.isChecked()); }
        });
        top.addView(autoplay, size(-2, -2));
        top.addView(button(Icon.PLUS, TEXT, 0.55f, "Save queue as playlist", new Runnable() {
            public void run() { addToPlaylist(new ArrayList<Track>(player.queue.items)); }
        }), size(dp(48), dp(48)));
        page.addView(top);

        upStatus = label(13, DIM, false);
        upStatus.setPadding(dp(16), dp(4), dp(16), dp(8));
        page.addView(upStatus);

        upList = new ListView(this);
        upList.setDivider(new ColorDrawable(0));
        upList.setDividerHeight(0);
        upList.setCacheColorHint(BG);
        upList.setSelector(new ColorDrawable(0));
        upAdapter = new BaseAdapter() {
            public int getCount() { return upTracks.size(); }
            public Object getItem(int p) { return upTracks.get(p); }
            public long getItemId(int p) { return p; }
            public View getView(final int p, View view, ViewGroup parent) {
                Holder h = holder(view);
                Track t = upTracks.get(p);
                boolean active = p == player.queue.index;
                String sub = active ? "Now playing  ·  " + t.artist
                        : player.queue.isSuggested(t) ? "Suggested  ·  " + t.subtitle() : t.subtitle();
                bindSong(h, t, active, sub, new Runnable() { public void run() { queueMenu(p); } });
                return h.box;
            }
        };
        upList.setAdapter(upAdapter);
        upList.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            public void onItemClick(AdapterView<?> a, View v, int p, long id) { player.playAt(p); }
        });
        upList.setOnItemLongClickListener(new AdapterView.OnItemLongClickListener() {
            public boolean onItemLongClick(AdapterView<?> a, View v, int p, long id) {
                queueMenu(p);
                return true;
            }
        });
        page.addView(upList, weighted(-1, 0));
        return page;
    }

    private void showUpNext() {
        if (player.current() == null) return;
        upNext.setVisibility(View.VISIBLE);
        onPlayerChanged();
        upList.setSelection(Math.max(0, player.queue.index));
    }

    private void queueMenu(final int p) {
        if (p < 0 || p >= player.queue.items.size()) return;
        final Track t = player.queue.items.get(p);
        ArrayList<String> names = new ArrayList<String>();
        ArrayList<Runnable> actions = new ArrayList<Runnable>();
        option(names, actions, "Play", new Runnable() { public void run() { player.playAt(player.queue.items.indexOf(t)); } });
        if (p > 0) option(names, actions, "Move up", new Runnable() { public void run() { shift(t, -1); } });
        if (p < player.queue.items.size() - 1)
            option(names, actions, "Move down", new Runnable() { public void run() { shift(t, 1); } });
        if (p != player.queue.index) option(names, actions, "Remove from queue", new Runnable() {
            public void run() { player.removeFromQueue(player.queue.items.indexOf(t)); }
        });
        commonOptions(t, names, actions);
        choose(t.title, names, actions);
    }

    /** Looks the song up again, since the queue may have changed while the menu was open. */
    private void shift(Track t, int by) {
        int at = player.queue.items.indexOf(t);
        if (at >= 0) player.moveInQueue(at, at + by);
    }

    // ---- data ----

    private void loadLocal() {
        local.clear();
        Cursor c = null;
        try {
            String[] cols = {MediaStore.Audio.Media._ID, MediaStore.Audio.Media.TITLE, MediaStore.Audio.Media.ARTIST,
                    MediaStore.Audio.Media.ALBUM_ID, MediaStore.Audio.Media.DURATION, MediaStore.Audio.Media.DATA};
            c = getContentResolver().query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, cols,
                    MediaStore.Audio.Media.IS_MUSIC + "!=0", null, MediaStore.Audio.Media.TITLE + " COLLATE NOCASE ASC");
            // Our downloads are named "title_<video id>.m4a".
            java.util.regex.Pattern ours = java.util.regex.Pattern.compile("/Kitchord Legacy/.*_([A-Za-z0-9_-]{11})\\.m4a$");
            while (c != null && c.moveToNext()) {
                String title = c.getString(1), artist = c.getString(2), path = c.getString(5), video = "";
                int seconds = c.getInt(4) / 1000;
                java.util.regex.Matcher m = path == null ? null : ours.matcher(path);
                if (m != null && m.find()) {
                    video = m.group(1);
                    Track known = player.store.info(video);
                    if (known != null) {
                        title = known.title;
                        artist = known.artist;
                        if (seconds == 0) seconds = known.seconds;
                    } else if (title != null) title = title.replace("_" + video, "");
                }
                local.add(new Track(true, c.getString(0), title, artist, c.getLong(3), seconds).from(video));
            }
        } catch (Exception e) {
            // No permission or no storage: the list just stays empty.
        } finally {
            if (c != null) c.close();
        }
    }

    private void searchOnline(final String query) {
        final int number = ++searchNumber;
        results.clear();
        searchStatus = "Searching…";
        refresh();
        final Handler main = new Handler();
        new Thread() {
            @Override public void run() {
                ArrayList<Track> found = null;
                String error = null;
                try { found = Api.search(query); }
                catch (Exception e) { error = e.getMessage(); }
                final ArrayList<Track> list = found;
                final String why = error;
                main.post(new Runnable() {
                    public void run() {
                        if (number != searchNumber) return;
                        if (list != null) results.addAll(list);
                        searchStatus = list == null ? "Search failed. Check Wi-Fi and TLS fix.\n" + why : "No results";
                        if (!isFinishing()) refresh();
                    }
                });
            }
        }.start();
    }

    private void hideKeyboard() {
        InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) imm.hideSoftInputFromWindow(search.getWindowToken(), 0);
        search.clearFocus();
    }

    // ---- player state on screen ----

    @Override public void onPlayerChanged() {
        if (player.errorReport != null) {
            dialog("Couldn't get the audio").setMessage(player.errorReport).setPositiveButton("OK", null).show();
            player.errorReport = null;
        }
        if (player.libraryChanged) {
            player.libraryChanged = false;
            loadLocal();
            refresh();
        }
        Track t = player.current();
        mini.setVisibility(t == null ? View.GONE : View.VISIBLE);
        adapter.notifyDataSetChanged();
        if (t == null) {
            full.setVisibility(View.GONE);
            upNext.setVisibility(View.GONE);
            return;
        }
        int icon = player.isPlaying() ? Icon.PAUSE : Icon.PLAY;
        miniPlay.setImageDrawable(new Icon(icon, TEXT, 0.55f));
        miniTitle.setText(t.title);
        miniSub.setText(player.message.length() > 0 ? player.message : t.artist);
        art.show(miniArt, t, dp(48));

        fullPlay.setImageDrawable(new Icon(icon, BG, 0.45f));
        fullTitle.setText(t.title);
        fullArtist.setText(t.artist);
        fullStatus.setText(player.message.length() > 0 ? player.message
                : player.sleepText().length() > 0 ? player.sleepText()
                : (player.queue.index + 1) + " of " + player.queue.items.size());
        boolean liked = player.store.isFavorite(t);
        fullLike.setImageDrawable(new Icon(liked ? Icon.HEART_FILLED : Icon.HEART, liked ? ACCENT : TEXT, 0.55f));
        fullSave.setVisibility(t.local ? View.GONE : View.VISIBLE);
        fullShuffle.setImageDrawable(new Icon(Icon.SHUFFLE, player.queue.shuffle ? ACCENT : DIM, 0.5f));
        fullRepeat.setImageDrawable(new Icon(player.repeat == Player.REPEAT_ONE ? Icon.REPEAT_ONE : Icon.REPEAT,
                player.repeat == Player.REPEAT_OFF ? DIM : ACCENT, 0.5f));
        if (full.getVisibility() == View.VISIBLE) art.show(fullArt, t, Math.min(720, getResources().getDisplayMetrics().widthPixels));
        Track next = player.queue.next();
        nextTitle.setText(next != null ? next.title + "  ·  " + next.artist
                : player.findingSimilar() ? "Finding similar songs…" : "End of queue");
        nextArt.setVisibility(next == null ? View.GONE : View.VISIBLE);
        if (next != null) art.show(nextArt, next, dp(40));
        if (upNext.getVisibility() == View.VISIBLE) {
            upTracks.clear();
            upTracks.addAll(player.queue.items);
            upAdapter.notifyDataSetChanged();
            autoplay.setChecked(player.store.autoplay());
            upStatus.setText(player.findingSimilar() ? "Finding similar songs…"
                    : count(upTracks.size()) + "  ·  ⋮ to move or remove");
        }
        showProgress();
    }

    private void showProgress() {
        if (player.current() == null) return;
        int position = player.position(), duration = player.duration();
        float done = duration > 0 ? Math.min(1f, position / (float) duration) : 0;
        miniProgress.setScaleX(done);
        if (full.getVisibility() != View.VISIBLE) return;
        total.setText(duration > 0 ? Track.time(duration / 1000) : "—:—");
        seek.setSecondaryProgress(player.downloadedPercent() * 10);
        if (!seeking) {
            seek.setProgress((int) (done * 1000));
            elapsed.setText(Track.time(position / 1000));
        }
    }
}
