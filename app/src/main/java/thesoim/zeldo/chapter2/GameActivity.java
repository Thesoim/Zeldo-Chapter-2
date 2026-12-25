package thesoim.zeldo.chapter2;
import android.app.Dialog;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.content.*;
import android.net.Uri;
import android.os.*;
import android.system.Os;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.*;
import org.libsdl.app.SDLActivity;

public class GameActivity extends SDLActivity {
  static native int nativeState();
  static native void nativeSave();
  static native void nativeCommand(int command, boolean down);
  static native void nativeTap(float x, float y);
  private Controls controls;
  private final Set<Integer> padKeys = new HashSet<>();
  private final Handler handler = new Handler(Looper.getMainLooper());
  private final Runnable poll = new Runnable() { public void run() {
    if (!mBrokenLibraries) { int s = nativeState(); controls.setState(s & 3, (s & 4) != 0, (s & 8) != 0); }
    handler.postDelayed(this, 100);
  }};

  @Override protected String[] getLibraries() { return new String[]{"SDL2", "SDL2_image", "SDL2_ttf", "main"}; }
  // SDL would otherwise allow portrait for a resizable window.
  @Override public void setOrientationBis(int w, int h, boolean resizable, String hint) {
    setRequestedOrientation(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
  }
  // A leftover marker means the previous session died while on screen.
  @Override protected void onStart() { super.onStart(); try { new File(getFilesDir(), "running").createNewFile(); } catch (IOException ignored) {} }
  @Override protected void onStop() { new File(getFilesDir(), "running").delete(); super.onStop(); }
  @Override protected String[] getArguments() { return new String[]{getFilesDir().getAbsolutePath()}; }

  @Override protected void onCreate(Bundle b) {
    File out = new File(getFilesDir(), "data.solarus");
    try {
      // Re-extract after every install or update.
      long stamp = getPackageManager().getPackageInfo(getPackageName(), 0).lastUpdateTime;
      if (!out.exists() || out.lastModified() < stamp) {
        File tmp = new File(out.getPath() + ".tmp");
        try (InputStream in = getAssets().open("data.solarus"); OutputStream os = new FileOutputStream(tmp)) {
          byte[] buf = new byte[65536];
          for (int n; (n = in.read(buf)) > 0;) os.write(buf, 0, n);
        }
        if (!tmp.renameTo(out)) throw new IOException("rename");
      }
      String lang = Locale.getDefault().getLanguage();
      Os.setenv("ZELDO_LANG", lang.equals("fr") ? "fr" : lang.equals("ar") ? "ar" : "en", true);
    } catch (Exception e) { throw new RuntimeException(e); }
    super.onCreate(b);
    if (Build.VERSION.SDK_INT >= 28) {
      WindowManager.LayoutParams p = getWindow().getAttributes();
      p.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
      getWindow().setAttributes(p);
    }
    controls = new Controls(this);
    addContentView(controls, new ViewGroup.LayoutParams(-1, -1));
  }

  @Override protected void onResume() { super.onResume(); immersive(); handler.post(poll); }
  @Override protected void onPause() {
    if (!mBrokenLibraries) nativeSave();
    controls.releaseAll(); releasePad(); resetCommands(); handler.removeCallbacks(poll); super.onPause();
  }
  @Override public void onWindowFocusChanged(boolean f) {
    super.onWindowFocusChanged(f);
    if (f) immersive(); else if (controls != null) { nativeSave(); controls.releaseAll(); releasePad(); resetCommands(); }
  }
  private void immersive() {
    getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
      | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
  }

  // Keys are reference counted so touch and gamepad never release each other's input.
  private final Map<Integer, Integer> held = new HashMap<>();
  void key(int code, boolean down) {
    int n = held.containsKey(code) ? held.get(code) : 0;
    if (down) { if (n == 0) onNativeKeyDown(code); held.put(code, n + 1); }
    else if (n > 0) { if (n == 1) onNativeKeyUp(code); held.put(code, n - 1); }
  }
  // Game commands (0..8: action, attack, item 1, item 2, pause, right, up, left, down) go straight to the engine.
  private final int[] heldCommands = new int[9];
  private final long[] pressedAt = new long[9];
  void command(int command, boolean down) {
    if (command < 0 || command > 8) return;
    if (down) {
      if (heldCommands[command]++ == 0) { pressedAt[command] = SystemClock.uptimeMillis(); nativeCommand(command, true); }
    } else if (heldCommands[command] > 0 && --heldCommands[command] == 0) {
      // A very short tap is held for at least 50 ms so the game always sees it; directions stop at once.
      long held = SystemClock.uptimeMillis() - pressedAt[command];
      if (command >= 5 || held >= 50) nativeCommand(command, false);
      else handler.postDelayed(() -> { if (heldCommands[command] == 0) nativeCommand(command, false); }, 50 - held);
    }
  }
  void resetCommands() { java.util.Arrays.fill(heldCommands, 0); nativeCommand(-1, false); }
  private static int commandFor(int key) {
    switch (key) {
      case KeyEvent.KEYCODE_SPACE: return 0; case KeyEvent.KEYCODE_C: return 1; case KeyEvent.KEYCODE_X: return 2;
      case KeyEvent.KEYCODE_V: return 3; case KeyEvent.KEYCODE_D: return 4; case KeyEvent.KEYCODE_DPAD_RIGHT: return 5;
      case KeyEvent.KEYCODE_DPAD_UP: return 6; case KeyEvent.KEYCODE_DPAD_LEFT: return 7; case KeyEvent.KEYCODE_DPAD_DOWN: return 8;
      default: return -1;
    }
  }
  private final Map<Integer, Integer> padRoute = new HashMap<>();   // pad key -> command, or -1 when sent as a key
  private void pad(int code, boolean down) {
    if (down) {
      if (!padKeys.add(code)) return;
      int command = controls.gameplay() ? commandFor(code) : -1;
      padRoute.put(code, command);
      if (command >= 0) command(command, true); else key(code, true);
    } else {
      if (!padKeys.remove(code)) return;
      Integer command = padRoute.remove(code);
      if (command != null && command >= 0) command(command, false); else key(code, false);
    }
  }
  private void releasePad() { for (int c : new ArrayList<>(padKeys)) pad(c, false); }

  @Override public boolean dispatchKeyEvent(KeyEvent e) {
    int k = e.getKeyCode(), to;
    switch (k) {
      case KeyEvent.KEYCODE_BUTTON_A: to = KeyEvent.KEYCODE_SPACE; break;
      case KeyEvent.KEYCODE_BUTTON_B: to = KeyEvent.KEYCODE_C; break;
      case KeyEvent.KEYCODE_BUTTON_X: case KeyEvent.KEYCODE_BUTTON_L1: case KeyEvent.KEYCODE_BUTTON_L2: to = KeyEvent.KEYCODE_X; break;
      case KeyEvent.KEYCODE_BUTTON_Y: case KeyEvent.KEYCODE_BUTTON_R1: case KeyEvent.KEYCODE_BUTTON_R2: to = KeyEvent.KEYCODE_V; break;
      case KeyEvent.KEYCODE_BUTTON_START: to = KeyEvent.KEYCODE_D; break;
      case KeyEvent.KEYCODE_BUTTON_SELECT: to = KeyEvent.KEYCODE_ESCAPE; break;
      case KeyEvent.KEYCODE_DPAD_UP: case KeyEvent.KEYCODE_DPAD_DOWN: case KeyEvent.KEYCODE_DPAD_LEFT: case KeyEvent.KEYCODE_DPAD_RIGHT: to = k; break;
      case KeyEvent.KEYCODE_BACK:
        if (e.getAction() == KeyEvent.ACTION_UP) controls.back();
        return true;
      default: return super.dispatchKeyEvent(e);
    }
    pad(to, e.getAction() == KeyEvent.ACTION_DOWN);
    return true;
  }

  @Override public boolean dispatchGenericMotionEvent(MotionEvent e) {
    if ((e.getSource() & InputDevice.SOURCE_JOYSTICK) != InputDevice.SOURCE_JOYSTICK) return super.dispatchGenericMotionEvent(e);
    float x = e.getAxisValue(MotionEvent.AXIS_X) + e.getAxisValue(MotionEvent.AXIS_HAT_X);
    float y = e.getAxisValue(MotionEvent.AXIS_Y) + e.getAxisValue(MotionEvent.AXIS_HAT_Y);
    pad(KeyEvent.KEYCODE_DPAD_LEFT, x < -.4f); pad(KeyEvent.KEYCODE_DPAD_RIGHT, x > .4f);
    pad(KeyEvent.KEYCODE_DPAD_UP, y < -.4f); pad(KeyEvent.KEYCODE_DPAD_DOWN, y > .4f);
    pad(KeyEvent.KEYCODE_X, Math.max(e.getAxisValue(MotionEvent.AXIS_LTRIGGER), e.getAxisValue(MotionEvent.AXIS_BRAKE)) > .4f);
    pad(KeyEvent.KEYCODE_V, Math.max(e.getAxisValue(MotionEvent.AXIS_RTRIGGER), e.getAxisValue(MotionEvent.AXIS_GAS)) > .4f);
    return true;
  }

  void telegram() {
    try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("tg://resolve?domain=thesoim"))); }
    catch (ActivityNotFoundException e) {
      try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://t.me/thesoim"))); } catch (ActivityNotFoundException ignored) {}
    }
  }

  /** Called by the quest's own menus (sol.main.android_command). Runs on the game thread. */
  public String luaCommand(String c) {
    String[] p = c.split(" ");
    switch (p[0]) {
      case "get": return String.valueOf(controls.prefs.getInt(p[1], p[1].equals("size") ? 100 : 70));
      case "size": case "alpha": controls.prefs.edit().putInt(p[0], Integer.parseInt(p[1])).apply(); controls.postInvalidate(); return "";
      case "edit": runOnUiThread(() -> { controls.editing = true; controls.invalidate(); }); return "";
      case "reset": runOnUiThread(controls::reset); return "";
      default: return "";
    }
  }
}
