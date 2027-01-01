package uz.mening.tv;

import android.app.*;
import android.graphics.Color;
import android.os.Bundle;
import android.view.*;
import android.widget.*;
import androidx.media3.common.*;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.ui.PlayerView;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.regex.*;

public class MainActivity extends Activity {
  static final int GOLD = Color.rgb(245, 180, 0);
  ExoPlayer player;
  LinearLayout panel;
  ListView groupList, channelList;
  final LinkedHashMap<String, List<String[]>> groups = new LinkedHashMap<>();
  List<String[]> current = new ArrayList<>();

  @Override public void onCreate(Bundle b) {
    super.onCreate(b);
    getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    FrameLayout root = new FrameLayout(this);
    root.setBackgroundColor(Color.BLACK);
    PlayerView view = new PlayerView(this);
    view.setUseController(false);
    player = new ExoPlayer.Builder(this).build();
    view.setPlayer(player);
    player.addListener(new Player.Listener() {
      @Override public void onPlayerError(PlaybackException e) { toast("Kanal ochilmadi"); }
    });
    view.setOnClickListener(v -> showPanel(panel.getVisibility() != View.VISIBLE));
    root.addView(view);

    panel = new LinearLayout(this);
    panel.setOrientation(LinearLayout.VERTICAL);
    panel.setBackgroundColor(Color.argb(230, 12, 12, 14));
    Button settings = new Button(this);
    settings.setText("FaxIPTV  •  Playlist silkasi");
    settings.setTextColor(GOLD);
    settings.setCompoundDrawablesWithIntrinsicBounds(R.drawable.logo, 0, 0, 0);
    settings.setOnClickListener(v -> askUrl());
    panel.addView(settings);
    LinearLayout cols = new LinearLayout(this);
    groupList = new ListView(this);
    channelList = new ListView(this);
    cols.addView(groupList, new LinearLayout.LayoutParams(0, -1, 2));
    cols.addView(channelList, new LinearLayout.LayoutParams(0, -1, 3));
    panel.addView(cols, new LinearLayout.LayoutParams(-1, 0, 1));
    root.addView(panel, new FrameLayout.LayoutParams(
        getResources().getDisplayMetrics().widthPixels * 2 / 3, -1));
    setContentView(root);

    groupList.setOnItemClickListener((a, v, i, id) -> {
      current = new ArrayList<>(groups.values()).get(i);
      List<String> names = new ArrayList<>();
      for (String[] c : current) names.add(c[0]);
      channelList.setAdapter(adapter(names));
    });
    channelList.setOnItemClickListener((a, v, i, id) -> {
      player.setMediaItem(MediaItem.fromUri(current.get(i)[1]));
      player.prepare();
      player.play();
      showPanel(false);
    });

    String url = getPreferences(0).getString("url", "");
    if (url.isEmpty()) askUrl(); else load(url);
  }

  ArrayAdapter<String> adapter(List<String> items) {
    return new ArrayAdapter<>(this, android.R.layout.simple_list_item_1, items);
  }

  void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }

  void showPanel(boolean show) {
    panel.setVisibility(show ? View.VISIBLE : View.GONE);
    if (show) channelList.requestFocus();
  }

  void askUrl() {
    EditText input = new EditText(this);
    input.setSingleLine();
    input.setHint("http://...m3u");
    input.setText(getPreferences(0).getString("url", ""));
    new AlertDialog.Builder(this).setTitle("IPTV silkasini kiriting").setView(input)
        .setPositiveButton("Saqlash", (d, w) -> {
          String url = input.getText().toString().trim();
          getPreferences(0).edit().putString("url", url).apply();
          load(url);
        }).setNegativeButton("Bekor", null).show();
  }

  void load(String url) {
    toast("Yuklanmoqda...");
    new Thread(() -> {
      LinkedHashMap<String, List<String[]>> result = new LinkedHashMap<>();
      try {
        URLConnection c = new URL(url).openConnection();
        c.setConnectTimeout(15000);
        c.setReadTimeout(30000);
        try (BufferedReader r = new BufferedReader(new InputStreamReader(c.getInputStream(), "UTF-8"))) {
          Pattern p = Pattern.compile("group-title=\"([^\"]*)\"");
          String line, name = null, group = "Boshqa";
          while ((line = r.readLine()) != null) {
            line = line.trim();
            if (line.startsWith("#EXTINF")) {
              name = line.substring(line.lastIndexOf(',') + 1).trim();
              Matcher m = p.matcher(line);
              group = m.find() && !m.group(1).isEmpty() ? m.group(1) : "Boshqa";
            } else if (name != null && !line.isEmpty() && !line.startsWith("#")) {
              if (!result.containsKey(group)) result.put(group, new ArrayList<>());
              result.get(group).add(new String[]{name, line});
              name = null;
            }
          }
        }
      } catch (Exception e) { result.clear(); }
      runOnUiThread(() -> {
        if (result.isEmpty()) { toast("Playlist yuklanmadi, silkani tekshiring"); return; }
        groups.clear();
        groups.putAll(result);
        groupList.setAdapter(adapter(new ArrayList<>(groups.keySet())));
        groupList.performItemClick(null, 0, 0);
        showPanel(true);
      });
    }).start();
  }

  @Override public void onBackPressed() {
    if (panel.getVisibility() != View.VISIBLE) showPanel(true); else super.onBackPressed();
  }

  @Override public boolean onKeyDown(int key, KeyEvent e) {
    if (panel.getVisibility() != View.VISIBLE
        && (key == KeyEvent.KEYCODE_DPAD_CENTER || key == KeyEvent.KEYCODE_ENTER)) {
      showPanel(true);
      return true;
    }
    return super.onKeyDown(key, e);
  }

  @Override protected void onStop() { super.onStop(); player.pause(); }
  @Override protected void onDestroy() { super.onDestroy(); player.release(); }
}
