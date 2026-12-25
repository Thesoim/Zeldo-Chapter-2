package thesoim.zeldo.chapter2;
import android.content.SharedPreferences;
import android.graphics.*;
import android.os.*;
import android.util.SparseIntArray;
import android.view.*;
import java.util.*;

/** Touch overlay. In gameplay: pixel-art buttons with function icons placed in the black side bars.
 *  Elsewhere: swipe and tap gestures. The stick follows one captured finger so it never flickers. */
class Controls extends View {
  private static final int K_F1 = KeyEvent.KEYCODE_F1;
  // 0 stick, 1 action, 2 sword, 3 item 1, 4 item 2, 5 pause, 6 save, 7 settings
  // What each button sends: 0..8 are Solarus game commands (action, attack, item 1, item 2, pause, right, up, left, down),
  // values from 1000 are keyboard keys (save and settings are key-bound in the quest).
  private static final int[] OUT = {0, 0, 1, 2, 3, 4, 1000 + KeyEvent.KEYCODE_ESCAPE, 1000 + K_F1};
  private static final String[][] ICON = {
    null,
    {".##########.","#..........#","#.##.##.##.#","#..........#",".##########.","...##.......","..##........",".#..........","............","............","............","............"},
    {"..........##",".........###","........###.",".......###..","..#...###...","..##.###....","...#####....","....###.....","...#####....","..##..##....",".##...#.....","##.........."},
    {"............","...######...","..########..",".##########.","############",".##########.","..########..","...######...","....####....",".....##.....","............","............"},
    null,
    {"............",".####..####.",".####..####.",".####..####.",".####..####.",".####..####.",".####..####.",".####..####.",".####..####.",".####..####.","............","............"},
    {"###########.","#.........##","#.#######.#.","#.#######.#.","#.........#.","#.#######.#.","#.#...#.#.#.","#.#...#.#.#.","#.#####.#.#.","###########.","............","............"},
    {"....####....",".#..####..#.",".##.####.##.","..########..","####....####","####....####","####....####","####....####","..########..",".##.####.##.",".#..####..#.","....####...."}};
  private static final String[] ARROW = {"....##....","...####...","..######..",".########."};
  private static final int[] DPAD = {6, 5, 8, 7};   // up, right, down, left commands

  private final GameActivity app;
  final SharedPreferences prefs;
  private final float[][] pos = new float[8][2];
  private final Set<Integer> down = new HashSet<>();
  private final Paint paint = new Paint();
  private final Map<String, Bitmap> cache = new HashMap<>();
  private final Typeface font;
  private final Bitmap telegram;
  private int state, dragging = -1, selected = -1;
  private final SparseIntArray owner = new SparseIntArray();   // pointer id -> button it pressed (0 = stick)
  private boolean mainMenu, mouseMenu, twoFingers, gesture, ready;
  private float startX, startY;
  boolean editing;

  Controls(GameActivity a) {
    super(a); app = a; prefs = a.getSharedPreferences("controls2", 0);
    font = Typeface.createFromAsset(a.getAssets(), "ui.ttf");
    telegram = BitmapFactory.decodeResource(a.getResources(), R.drawable.telegram);
    paint.setTextAlign(Paint.Align.CENTER); paint.setFakeBoldText(true); paint.setFilterBitmap(false);
  }

  // ---- layout: side bars are the black areas left and right of the 4:3 game picture
  private float bar(int w, int h) { return Math.max(0, (w - h * 4f / 3f) / 2f); }
  private void defaults(int i, int w, int h, float[] out) {
    float b = bar(w, h), u = h * .117f, cl, cr;
    if (b >= h * .34f) { cl = b / 2; cr = w - b / 2; } else { cl = h * .26f; cr = w - h * .27f; }
    float x, y;
    switch (i) {
      case 0: x = cl; y = h * .70f; break;
      case 1: x = cr + u; y = h * .70f; break;       // action, right
      case 2: x = cr; y = h * .70f + u; break;       // sword, bottom
      case 3: x = cr - u; y = h * .70f; break;       // item 1, left
      case 4: x = cr; y = h * .70f - u; break;       // item 2, top
      case 5: x = cr; y = h * .10f; break;
      case 6: x = cr - h * .13f; y = h * .10f; break;
      default: x = cr + h * .13f; y = h * .10f;
    }
    out[0] = x / w; out[1] = y / h;
  }
  @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
    float[] d = new float[2];
    for (int i = 0; i < 8; i++) {
      defaults(i, w, h, d);
      pos[i][0] = prefs.getFloat("x" + i, d[0]); pos[i][1] = prefs.getFloat("y" + i, d[1]);
    }
    cache.clear(); ready = w > 0 && h > 0;
  }
  void setState(int s, boolean menu, boolean mouse) {
    boolean changed = s != state || menu != mainMenu;
    if (s != state) { releaseAll(); app.resetCommands(); state = s; }
    mainMenu = menu; mouseMenu = mouse;
    if (changed) invalidate();
  }
  void reset() {
    SharedPreferences.Editor e = prefs.edit();
    for (int i = 0; i < 8; i++) e.remove("x" + i).remove("y" + i).remove("s" + i);
    e.apply(); onSizeChanged(getWidth(), getHeight(), 0, 0); invalidate();
  }
  /** Leaves layout editing; the game's own settings menu is reopened. */
  void stopEdit() { editing = false; dragging = selected = -1; invalidate(); tap(K_F1); }
  void back() { if (editing) stopEdit(); else tap(state == 1 ? K_F1 : KeyEvent.KEYCODE_D); }
  private float radius(int i) {
    float base = getHeight() * (i == 0 ? .16f : i > 4 ? .05f : .078f);
    return base * prefs.getInt("size", 100) / 100f * prefs.getInt("s" + i, 100) / 100f;
  }

  // ---- key output
  private void apply(Set<Integer> now) {
    boolean changed = false;
    for (int k : new ArrayList<>(down)) if (!now.contains(k)) { send(k, false); down.remove(k); changed = true; }
    for (int k : now) if (down.add(k)) { send(k, true); changed = true; }
    if (changed) invalidate();
  }
  private void send(int code, boolean pressed) { if (code >= 1000) app.key(code - 1000, pressed); else app.command(code, pressed); }
  boolean gameplay() { return state == 1; }
  void releaseAll() { owner.clear(); apply(new HashSet<>()); gesture = false; }
  private void tap(int key) { app.key(key, true); new Handler(Looper.getMainLooper()).postDelayed(() -> app.key(key, false), 80); }

  // ---- drawing (pixel art is rendered once into bitmaps)
  private void blocks(Canvas c, String[] rows, float cx, float cy, float p, int color, int turns) {
    int h = rows.length, w = rows[0].length();
    paint.setColor(color); paint.setAlpha(255);
    for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) if (rows[y].charAt(x) == '#') {
      float u = x - w / 2f, v = y - h / 2f, t;
      for (int k = 0; k < turns; k++) { t = u; u = -v - 1; v = t; }
      c.drawRect(cx + u * p, cy + v * p, cx + (u + 1) * p, cy + (v + 1) * p, paint);
    }
  }
  private void disc(Canvas c, float x, float y, float r, int fill) {
    float p = Math.max(1, r / 8);
    for (int i = -8; i < 8; i++) for (int j = -8; j < 8; j++) {
      double d = Math.hypot(i + .5, j + .5);
      if (d > 8) continue;
      paint.setColor(d > 6.8 ? 0xffffd84a : fill); paint.setAlpha(255);
      c.drawRect(x + i * p, y + j * p, x + (i + 1) * p, y + (j + 1) * p, paint);
    }
  }
  private void label(Canvas c, String s, float x, float y, float size) {
    paint.setTypeface(font); paint.setColor(Color.WHITE); paint.setAlpha(255); paint.setTextSize(size); c.drawText(s, x, y + size / 3, paint);
  }
  private Bitmap face(int i, boolean on) {
    int r = Math.max(8, (int) radius(i));
    String key = i + ":" + on + ":" + r;
    Bitmap b = cache.get(key);
    if (b != null) return b;
    b = Bitmap.createBitmap(r * 2, r * 2, Bitmap.Config.ARGB_8888);
    Canvas c = new Canvas(b);
    disc(c, r, r, r, on ? 0xff2f6fd0 : 0xff231b4d);
    float p = r / 6.5f * .75f;
    if (i == 0) {
      for (int k = 0; k < 4; k++) {
        double ang = k * Math.PI / 2 - Math.PI / 2;
        blocks(c, ARROW, r + (float) Math.cos(ang) * r * .58f, r + (float) Math.sin(ang) * r * .58f, r / 14f, 0xffffffff, k);
      }
    } else if (i == 4) { blocks(c, ICON[3], r, r, p, 0xff5ad66a, 0); label(c, "2", r * 1.55f, r * 1.5f, r * .55f); }
    else {
      blocks(c, ICON[i], r, r, p, i == 2 ? 0xffd8e8ff : i == 3 ? 0xff5ad66a : 0xffffffff, 0);
      if (i == 3) label(c, "1", r * 1.55f, r * 1.5f, r * .55f);
    }
    cache.put(key, b); return b;
  }
  private int safeLeft() {
    WindowInsets in = getRootWindowInsets(); if (in == null) return 0;
    int v = in.getSystemWindowInsetLeft();
    if (Build.VERSION.SDK_INT >= 28 && in.getDisplayCutout() != null) v = Math.max(v, in.getDisplayCutout().getSafeInsetLeft());
    return v;
  }

  @Override protected void onDraw(Canvas c) {
    if (!ready) return;
    int w = getWidth(), h = getHeight(), a = prefs.getInt("alpha", 70) * 255 / 100;
    Paint bp = new Paint(); bp.setFilterBitmap(false);
    if (state == 1 || editing) {
      for (int i = 0; i < 8; i++) {
        float x = pos[i][0] * w, y = pos[i][1] * h, r = Math.max(8, (int) radius(i));
        boolean on = i > 0 && down.contains(OUT[i]);
        bp.setAlpha(editing && i == selected ? 255 : a);
        c.drawBitmap(face(i, on), x - r, y - r, bp);
        if (i == 0) {
          for (int k = 0; k < 4; k++) if (down.contains(DPAD[k])) {   // lit arrows
            double ang = k * Math.PI / 2 - Math.PI / 2;
            blocks(c, ARROW, x + (float) Math.cos(ang) * r * .58f, y + (float) Math.sin(ang) * r * .58f, r / 14f, 0xff7fd0ff, k);
          }
        }
      }
      if (editing) {
        disc(c, w * .5f, h * .1f, h * .07f, 0xff2e7d32); label(c, "OK", w * .5f, h * .1f, h * .06f);
        if (selected >= 0) {
          disc(c, w * .42f, h * .22f, h * .06f, 0xff8a1f3d); label(c, "-", w * .42f, h * .22f, h * .08f);
          disc(c, w * .58f, h * .22f, h * .06f, 0xff2e7d32); label(c, "+", w * .58f, h * .22f, h * .08f);
        }
      }
    } else if (mainMenu) {
      float m = Math.max(safeLeft(), h * .035f), size = h * .15f, t = h * .036f;
      c.drawBitmap(telegram, null, new RectF(m, h * .04f, m + size, h * .04f + size), bp);
      paint.setTypeface(font); paint.setTextSize(t); paint.setFakeBoldText(false);
      paint.setColor(0xff000000); paint.setAlpha(160);
      paint.setTextAlign(Paint.Align.LEFT);  c.drawText("Port By: The Soim", m + 2, h - h * .04f + 2, paint);
      paint.setTextAlign(Paint.Align.RIGHT); c.drawText("Release: v1.0.0", w - m + 2, h - h * .04f + 2, paint);
      paint.setColor(Color.WHITE); paint.setAlpha(255);
      paint.setTextAlign(Paint.Align.LEFT);  c.drawText("Port By: The Soim", m, h - h * .04f, paint);
      paint.setTextAlign(Paint.Align.RIGHT); c.drawText("Release: v1.0.0", w - m, h - h * .04f, paint);
      paint.setTextAlign(Paint.Align.CENTER); paint.setFakeBoldText(true);
    }
  }

  // ---- touch
  private Set<Integer> stickKeys(float dx, float dy, float r) {
    Set<Integer> s = new HashSet<>();
    double d = Math.hypot(dx, dy);
    boolean was = !Collections.disjoint(down, Arrays.asList(DPAD[0], DPAD[1], DPAD[2], DPAD[3]));
    if (d < r * (was ? .22 : .32)) return s;       // dead zone with hysteresis
    double lo = was ? .30 : .42;
    if (dx < -d * lo) s.add(DPAD[3]); if (dx > d * lo) s.add(DPAD[1]);
    if (dy < -d * lo) s.add(DPAD[0]); if (dy > d * lo) s.add(DPAD[2]);
    return s;
  }

  @Override public boolean onTouchEvent(MotionEvent e) {
    int action = e.getActionMasked(), w = getWidth(), h = getHeight();
    float x = e.getX(), y = e.getY();
    if (editing) {
      if (action == MotionEvent.ACTION_DOWN) {
        if (Math.hypot(x - w * .5f, y - h * .1f) < h * .07f) { stopEdit(); return true; }
        for (int s = -1; s <= 1; s += 2)
          if (selected >= 0 && Math.hypot(x - w * (.5f + s * .08f), y - h * .22f) < h * .06f) {
            prefs.edit().putInt("s" + selected, Math.max(60, Math.min(180, prefs.getInt("s" + selected, 100) + s * 10))).apply();
            cache.clear(); invalidate(); return true;
          }
        for (int i = 0; i < 8; i++) if (Math.hypot(x - pos[i][0] * w, y - pos[i][1] * h) < radius(i)) dragging = selected = i;
      }
      if (action == MotionEvent.ACTION_MOVE && dragging >= 0) { pos[dragging][0] = x / w; pos[dragging][1] = y / h; }
      if (action == MotionEvent.ACTION_UP && dragging >= 0) {
        prefs.edit().putFloat("x" + dragging, pos[dragging][0]).putFloat("y" + dragging, pos[dragging][1]).apply(); dragging = -1;
      }
      invalidate(); return true;
    }
    if (state == 1) {
      if (action == MotionEvent.ACTION_CANCEL) { releaseAll(); return true; }
      int ai = e.getActionIndex(), aid = e.getPointerId(ai);
      boolean lifting = action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_POINTER_UP;
      if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_POINTER_DOWN) {
        // Each finger owns the button it landed on until it lifts, so sliding or two fingers never steal input.
        float px = e.getX(ai), py = e.getY(ai);
        int best = -1; double bestDist = Double.MAX_VALUE;
        if (owner.indexOfValue(0) < 0 && Math.hypot(px - pos[0][0] * w, py - pos[0][1] * h) <= radius(0) * 1.7) best = 0;
        else for (int i = 1; i < 8; i++) {
          double d = Math.hypot(px - pos[i][0] * w, py - pos[i][1] * h);
          if (d <= radius(i) * 1.25 && d < bestDist) { best = i; bestDist = d; }
        }
        if (best >= 0) owner.put(aid, best);
      }
      if (lifting) owner.delete(aid);
      Set<Integer> now = new HashSet<>();
      for (int p = 0; p < e.getPointerCount(); p++) {
        int id = e.getPointerId(p);
        if (lifting && id == aid) continue;
        int b = owner.get(id, -1);
        if (b < 0) continue;
        float dx = e.getX(p) - pos[b][0] * w, dy = e.getY(p) - pos[b][1] * h;
        if (b == 0) now.addAll(stickKeys(dx, dy, radius(0)));
        else if (Math.hypot(dx, dy) <= radius(b) * 2.4) now.add(OUT[b]);
        else owner.delete(id);       // slid far away from the button
      }
      apply(now); return true;
    }
    if (action == MotionEvent.ACTION_DOWN) { startX = x; startY = y; twoFingers = false; gesture = true; }
    else if (action == MotionEvent.ACTION_POINTER_DOWN) twoFingers = true;
    else if (action == MotionEvent.ACTION_UP && gesture) {
      gesture = false;
      float dx = x - startX, dy = y - startY, min = h * .08f, m = Math.max(safeLeft(), h * .035f);
      if (twoFingers) tap(KeyEvent.KEYCODE_D);
      else if (Math.max(Math.abs(dx), Math.abs(dy)) > min) tap(Math.abs(dx) > Math.abs(dy)
        ? (dx > 0 ? KeyEvent.KEYCODE_DPAD_RIGHT : KeyEvent.KEYCODE_DPAD_LEFT) : (dy > 0 ? KeyEvent.KEYCODE_DPAD_DOWN : KeyEvent.KEYCODE_DPAD_UP));
      else if (mainMenu && x < m + h * .15f + h * .02f && y < h * .04f + h * .15f + h * .02f) app.telegram();
      else if (mouseMenu) GameActivity.nativeTap(x / w, y / h);   // direct touch on the game's own menus
      else tap(KeyEvent.KEYCODE_SPACE);
    }
    return true;
  }
}
