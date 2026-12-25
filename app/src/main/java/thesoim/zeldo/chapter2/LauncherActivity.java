package thesoim.zeldo.chapter2;
import android.app.*;
import android.content.*;
import android.os.*;
import android.widget.*;
import java.io.*;

/** Starts the game, or shows the log of a previous crash so it can be reported. */
public class LauncherActivity extends Activity {
  @Override protected void onCreate(Bundle b) {
    super.onCreate(b);
    File marker = new File(getFilesDir(), "running");
    long installed = 0;
    try { installed = getPackageManager().getPackageInfo(getPackageName(), 0).lastUpdateTime; } catch (Exception ignored) {}
    boolean crashed = marker.exists() && marker.lastModified() >= installed;  // ignore markers left by an older install
    marker.delete();
    if (!crashed) { play(); return; }
    String log = read();
    TextView t = new TextView(this); t.setText(log); t.setTextIsSelectable(true); t.setTextSize(10);
    ScrollView s = new ScrollView(this); s.addView(t); s.post(() -> s.fullScroll(android.view.View.FOCUS_DOWN));
    new AlertDialog.Builder(this).setTitle("Crash log").setView(s).setCancelable(false)
      .setNeutralButton("Copy", (d, w) -> {
        ((ClipboardManager) getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("crash", log)); play(); })
      .setPositiveButton("Play", (d, w) -> play()).show();
  }
  private void play() { startActivity(new Intent(this, GameActivity.class)); finish(); }
  // Only the lines that explain a crash; the raw log is mostly window-system noise.
  private String read() {
    java.util.regex.Pattern keep = java.util.regex.Pattern.compile(
      "SDL/APP|SDL |Solarus|AndroidRuntime|FORTIFY|Fatal signal|Abort message|backtrace|#\\d\\d pc|DEBUG  |ALSOFT|lua|thesoim| F |libEGL|Adreno.*(Error|fail)");
    java.util.ArrayDeque<String> lines = new java.util.ArrayDeque<>();
    try (BufferedReader r = new BufferedReader(new InputStreamReader(
        new ProcessBuilder("logcat", "-d", "-b", "main,crash", "-t", "4000", "*:I").redirectErrorStream(true).start().getInputStream()))) {
      for (String line; (line = r.readLine()) != null;) {
        if (line.contains("Access denied") || line.contains("VRI[") || !keep.matcher(line).find()) continue;
        lines.add(line.length() > 260 ? line.substring(0, 260) : line);
        if (lines.size() > 90) lines.removeFirst();
      }
    } catch (IOException e) { lines.add(e.toString()); }
    StringBuilder out = new StringBuilder(Build.MODEL + " API " + Build.VERSION.SDK_INT + " build 1.0.0-r6\n");
    for (String l : lines) out.append(l).append('\n');
    return out.toString();
  }
}
