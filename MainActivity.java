package uz.mening.tv;

import android.app.*;
import android.content.SharedPreferences;
import android.graphics.*;
import android.graphics.drawable.*;
import android.os.*;
import android.text.*;
import android.util.LruCache;
import android.view.*;
import android.widget.*;
import androidx.media3.common.*;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.ui.PlayerView;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.regex.*;

public class MainActivity extends Activity {
    static final String ALL = "Barcha kanallar", FAV = "★ Sevimlilar";
    static final int GOLD = 0xFFFFB703, PANEL = 0xE60B1D30;

    static class Channel { String name = "Kanal", group = "Boshqa", logo = "", url; }

    final List<Channel> all = new ArrayList<>(), shown = new ArrayList<>(), playing = new ArrayList<>();
    final List<String> groups = new ArrayList<>();
    final ExecutorService io = Executors.newFixedThreadPool(3);
    final Handler ui = new Handler(Looper.getMainLooper());
    final LruCache<String, Bitmap> logos = new LruCache<>(150);
    Set<String> favs;
    SharedPreferences prefs;
    ExoPlayer player;
    LinearLayout panel;
    TextView info;
    EditText search;
    ListView groupList, channelList;
    BaseAdapter groupAdapter, channelAdapter;
    String group = ALL;
    Channel current;
    final Runnable hideInfo = () -> info.setVisibility(View.GONE);

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        prefs = getPreferences(MODE_PRIVATE);
        favs = new HashSet<>(prefs.getStringSet("favs", new HashSet<>()));

        player = new ExoPlayer.Builder(this).build();
        player.addListener(new Player.Listener() {
            @Override public void onPlayerError(PlaybackException e) { showInfo("Kanal ochilmadi. Boshqa kanalni tanlang."); }
        });
        PlayerView video = new PlayerView(this);
        video.setPlayer(player);
        video.setUseController(false);
        video.setFocusable(false);
        video.setOnClickListener(v -> togglePanel());

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        root.addView(video, new FrameLayout.LayoutParams(-1, -1));

        panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackgroundColor(PANEL);
        panel.setPadding(dp(16), dp(12), dp(16), dp(8));

        LinearLayout top = new LinearLayout(this);
        TextView title = text("FaxIPTV", 24, GOLD);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        top.addView(title, new LinearLayout.LayoutParams(dp(150), -2));
        search = new EditText(this);
        search.setHint("Kanal qidirish");
        search.setSingleLine();
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            public void onTextChanged(CharSequence s, int a, int b, int c) {}
            public void afterTextChanged(Editable s) { filter(); }
        });
        top.addView(search, new LinearLayout.LayoutParams(0, -2, 1));
        Button link = new Button(this);
        link.setText("Pleylist");
        link.setOnClickListener(v -> askUrl());
        top.addView(link);
        panel.addView(top);

        LinearLayout lists = new LinearLayout(this);
        groupList = list();
        channelList = list();
        lists.addView(groupList, new LinearLayout.LayoutParams(0, -1, 1));
        lists.addView(channelList, new LinearLayout.LayoutParams(0, -1, 2));
        panel.addView(lists, new LinearLayout.LayoutParams(-1, 0, 1));
        panel.addView(text("OK: ochish   •   OK ni bosib turish: sevimlilarga qo‘shish", 12, 0xFF9FB3C8));
        root.addView(panel, new FrameLayout.LayoutParams(Math.min(dp(640), getResources().getDisplayMetrics().widthPixels), -1));

        info = text("", 18, Color.WHITE);
        info.setBackgroundColor(PANEL);
        info.setPadding(dp(20), dp(12), dp(20), dp(12));
        info.setVisibility(View.GONE);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.END);
        lp.setMargins(dp(24), dp(24), dp(24), dp(24));
        root.addView(info, lp);
        setContentView(root);

        groupAdapter = new Rows() {
            public int getCount() { return groups.size(); }
            public View getView(int i, View v, ViewGroup p) {
                TextView t = v == null ? row() : (TextView) v;
                t.setText(groups.get(i));
                t.setTextColor(groups.get(i).equals(group) ? GOLD : Color.WHITE);
                return t;
            }
        };
        channelAdapter = new Rows() {
            public int getCount() { return shown.size(); }
            public View getView(int i, View v, ViewGroup p) {
                TextView t = v == null ? row() : (TextView) v;
                Channel c = shown.get(i);
                t.setText((i + 1) + ".  " + c.name + (favs.contains(c.url) ? "  ★" : ""));
                logo(t, c.logo);
                return t;
            }
        };
        groupList.setAdapter(groupAdapter);
        channelList.setAdapter(channelAdapter);
        groupList.setOnItemClickListener((a, v, i, id) -> { group = groups.get(i); groupAdapter.notifyDataSetChanged(); filter(); });
        channelList.setOnItemClickListener((a, v, i, id) -> {
            playing.clear();
            playing.addAll(shown);
            play(shown.get(i));
            panel.setVisibility(View.GONE);
        });
        channelList.setOnItemLongClickListener((a, v, i, id) -> {
            String u = shown.get(i).url;
            if (!favs.remove(u)) favs.add(u);
            prefs.edit().putStringSet("favs", new HashSet<>(favs)).apply();
            filter();
            return true;
        });

        String url = prefs.getString("url", "");
        if (url.isEmpty()) askUrl(); else load(url);
    }

    abstract static class Rows extends BaseAdapter {
        public Object getItem(int i) { return i; }
        public long getItemId(int i) { return i; }
    }

    int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    TextView text(String s, int size, int color) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(color);
        return t;
    }

    TextView row() {
        TextView t = text("", 17, Color.WHITE);
        t.setMinHeight(dp(48));
        t.setGravity(Gravity.CENTER_VERTICAL);
        t.setPadding(dp(12), dp(4), dp(12), dp(4));
        t.setCompoundDrawablePadding(dp(12));
        return t;
    }

    ListView list() {
        ListView l = new ListView(this);
        l.setDivider(null);
        StateListDrawable s = new StateListDrawable();
        GradientDrawable g = new GradientDrawable();
        g.setColor(0x33FFB703);
        g.setStroke(dp(2), GOLD);
        g.setCornerRadius(dp(8));
        s.addState(new int[]{android.R.attr.state_focused}, g);
        s.addState(new int[]{android.R.attr.state_pressed}, g);
        s.addState(new int[]{}, new ColorDrawable(Color.TRANSPARENT));
        l.setSelector(s);
        return l;
    }

    void logo(TextView t, String url) {
        t.setTag(url);
        Bitmap b = url.isEmpty() ? null : logos.get(url);
        Drawable d = b != null ? new BitmapDrawable(getResources(), b) : new ColorDrawable(0x22FFFFFF);
        d.setBounds(0, 0, dp(48), dp(32));
        t.setCompoundDrawables(d, null, null, null);
        if (b != null || url.isEmpty()) return;
        io.execute(() -> {
            try (InputStream in = open(url)) {
                Bitmap raw = BitmapFactory.decodeStream(in);
                if (raw == null) return;
                logos.put(url, Bitmap.createScaledBitmap(raw, dp(48), dp(32), true));
                ui.post(() -> { if (url.equals(t.getTag())) logo(t, url); });
            } catch (Exception ignored) {}
        });
    }

    InputStream open(String url) throws IOException {
        URLConnection c = new URL(url).openConnection();
        c.setConnectTimeout(10000);
        c.setReadTimeout(15000);
        return c.getInputStream();
    }

    List<String[]> saved() {
        List<String[]> r = new ArrayList<>();
        for (String line : prefs.getString("lists", "").split("\n")) {
            String[] x = line.split("\t");
            if (x.length == 2) r.add(x);
        }
        return r;
    }

    void store(List<String[]> r) {
        StringBuilder b = new StringBuilder();
        for (String[] x : r) b.append(x[0]).append('\t').append(x[1]).append('\n');
        prefs.edit().putString("lists", b.toString()).apply();
    }

    void askUrl() {
        List<String[]> r = saved();
        List<String> items = new ArrayList<>();
        for (String[] x : r) items.add(x[0]);
        items.add("+ M3U havola qo‘shish");
        items.add("+ Xtream orqali kirish");
        if (!r.isEmpty()) items.add("Joriy pleylistni o‘chirish");
        new AlertDialog.Builder(this).setTitle("FaxIPTV pleylistlari")
            .setItems(items.toArray(new String[0]), (d, i) -> {
                if (i < r.size()) use(r.get(i)[1]);
                else if (i == r.size()) form(false);
                else if (i == r.size() + 1) form(true);
                else {
                    r.removeIf(x -> x[1].equals(prefs.getString("url", "")));
                    store(r);
                    prefs.edit().remove("url").apply();
                    player.stop();
                    current = null;
                    all.clear(); shown.clear(); playing.clear(); groups.clear();
                    groupAdapter.notifyDataSetChanged();
                    channelAdapter.notifyDataSetChanged();
                    askUrl();
                }
            }).show();
    }

    void use(String url) {
        prefs.edit().putString("url", url).apply();
        load(url);
    }

    EditText field(LinearLayout box, String hint) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setSingleLine();
        box.addView(e);
        return e;
    }

    void form(boolean xtream) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), 0, dp(20), 0);
        EditText name = field(box, "Pleylist nomi");
        EditText url = field(box, xtream ? "Server: http://manzil:port" : "http://...m3u");
        EditText user = xtream ? field(box, "Login") : null;
        EditText pass = xtream ? field(box, "Parol") : null;
        ScrollView scroll = new ScrollView(this);
        scroll.addView(box);
        new AlertDialog.Builder(this).setTitle(xtream ? "Xtream orqali kirish" : "M3U havola").setView(scroll)
            .setPositiveButton("Saqlash", (d, w) -> {
                String u = url.getText().toString().trim();
                if (u.isEmpty()) return;
                if (xtream) u = u.replaceAll("/+$", "") + "/get.php?username=" + android.net.Uri.encode(user.getText().toString().trim())
                        + "&password=" + android.net.Uri.encode(pass.getText().toString().trim()) + "&type=m3u_plus&output=m3u8";
                String n = name.getText().toString().replaceAll("[\t\n]", " ").trim();
                List<String[]> r = saved();
                r.add(new String[]{n.isEmpty() ? "Pleylist " + (r.size() + 1) : n, u});
                store(r);
                use(u);
            }).setNegativeButton("Bekor", null).show();
    }

    void load(String url) {
        showInfo("Kanallar yuklanmoqda…");
        new Thread(() -> {
            List<Channel> out = new ArrayList<>();
            try (BufferedReader r = new BufferedReader(new InputStreamReader(open(url), "UTF-8"))) {
                Pattern g = Pattern.compile("group-title=\"([^\"]*)\""), l = Pattern.compile("tvg-logo=\"([^\"]*)\"");
                Channel c = null;
                String line;
                while ((line = r.readLine()) != null) {
                    line = line.trim();
                    if (line.startsWith("#EXTINF")) {
                        c = new Channel();
                        Matcher m = g.matcher(line);
                        if (m.find() && !m.group(1).isEmpty()) c.group = m.group(1);
                        m = l.matcher(line);
                        if (m.find()) c.logo = m.group(1);
                        int comma = line.indexOf(',', line.lastIndexOf('"') + 1);
                        if (comma >= 0) c.name = line.substring(comma + 1).trim();
                    } else if (c != null && !line.isEmpty() && !line.startsWith("#")) {
                        c.url = line;
                        out.add(c);
                        c = null;
                    }
                }
            } catch (Exception e) { out.clear(); }
            ui.post(() -> loaded(out));
        }).start();
    }

    void loaded(List<Channel> out) {
        if (out.isEmpty()) { showInfo("Pleylist yuklanmadi. Havolani tekshiring."); return; }
        all.clear();
        all.addAll(out);
        Set<String> names = new LinkedHashSet<>(Arrays.asList(ALL, FAV));
        for (Channel c : all) names.add(c.group);
        groups.clear();
        groups.addAll(names);
        group = ALL;
        groupAdapter.notifyDataSetChanged();
        filter();
        channelList.requestFocus();
        showInfo(all.size() + " ta kanal yuklandi");
        String last = prefs.getString("last", "");
        for (Channel c : all) if (c.url.equals(last)) {
            playing.clear();
            playing.addAll(all);
            play(c);
            panel.setVisibility(View.GONE);
            break;
        }
    }

    void filter() {
        String q = search.getText().toString().trim().toLowerCase();
        shown.clear();
        for (Channel c : all) {
            boolean inGroup = group.equals(ALL) || (group.equals(FAV) ? favs.contains(c.url) : c.group.equals(group));
            if (inGroup && c.name.toLowerCase().contains(q)) shown.add(c);
        }
        if (channelAdapter != null) channelAdapter.notifyDataSetChanged();
    }

    void play(Channel c) {
        current = c;
        prefs.edit().putString("last", c.url).apply();
        player.setMediaItem(MediaItem.fromUri(c.url));
        player.prepare();
        player.play();
        showInfo(c.name);
    }

    void step(int d) {
        if (playing.isEmpty()) return;
        int i = (playing.indexOf(current) + d + playing.size()) % playing.size();
        play(playing.get(i));
    }

    void showInfo(String s) {
        info.setText(s);
        info.setVisibility(View.VISIBLE);
        ui.removeCallbacks(hideInfo);
        ui.postDelayed(hideInfo, 4000);
    }

    void togglePanel() {
        boolean open = panel.getVisibility() != View.VISIBLE;
        panel.setVisibility(open ? View.VISIBLE : View.GONE);
        if (open) channelList.requestFocus();
    }

    @Override public boolean onKeyDown(int key, KeyEvent e) {
        if (key == KeyEvent.KEYCODE_MENU) { togglePanel(); return true; }
        if (key == KeyEvent.KEYCODE_CHANNEL_UP) { step(1); return true; }
        if (key == KeyEvent.KEYCODE_CHANNEL_DOWN) { step(-1); return true; }
        if (panel.getVisibility() != View.VISIBLE) {
            if (key == KeyEvent.KEYCODE_DPAD_UP) { step(1); return true; }
            if (key == KeyEvent.KEYCODE_DPAD_DOWN) { step(-1); return true; }
            if (key == KeyEvent.KEYCODE_DPAD_CENTER || key == KeyEvent.KEYCODE_ENTER) { togglePanel(); return true; }
        }
        return super.onKeyDown(key, e);
    }

    @Override public void onBackPressed() {
        if (panel.getVisibility() != View.VISIBLE) togglePanel();
        else super.onBackPressed();
    }

    @Override protected void onStart() { super.onStart(); if (current != null) player.play(); }
    @Override protected void onStop() { super.onStop(); player.pause(); }
    @Override protected void onDestroy() { player.release(); io.shutdownNow(); super.onDestroy(); }
}
