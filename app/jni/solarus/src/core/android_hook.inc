#include "solarus/core/Savegame.h"
#include "solarus/entities/Hero.h"
#include "solarus/core/MainLoop.h"
#include "solarus/core/GameCommands.h"
#include "solarus/core/InputEvent.h"
#include <mutex>
#include <vector>
#include "solarus/graphics/Video.h"
#include "solarus/lua/LuaContext.h"
#include <SDL.h>
#ifdef __ANDROID__
#include <jni.h>
#endif
#include <atomic>
// 0 = menus, 1 = gameplay, 2 = in game but paused/dialog/cutscene
static std::atomic<int> g_state{0};
static std::atomic<bool> g_save{false};
static std::atomic<bool> g_main_menu{false};
// True while the title screen or the savegame menu is displayed.
static bool main_menu_visible(Solarus::LuaContext& ctx) {
  lua_State* L = ctx.get_internal_state();
  const char* code =
    "local function on(n) local ok, m = pcall(require, n) return ok and type(m) == 'table' and sol.menu.is_started(m) end "
    "return on('scripts/menus/title_screen') or on('scripts/menus/savegames')";
  int top = lua_gettop(L);
  bool result = luaL_loadstring(L, code) == 0 && lua_pcall(L, 0, 1, 0) == 0 && lua_toboolean(L, -1);
  lua_settop(L, top);
  return result;
}
#ifdef __ANDROID__
// sol.main.android_command(string) -> string : lets the quest's own menus configure the touch overlay.
static int lua_android_command(lua_State* L) {
  const char* cmd = luaL_checkstring(L, 1);
  JNIEnv* env = static_cast<JNIEnv*>(SDL_AndroidGetJNIEnv());
  jobject activity = static_cast<jobject>(SDL_AndroidGetActivity());
  std::string out;
  if (env != nullptr && activity != nullptr) {
    jclass cls = env->GetObjectClass(activity);
    jmethodID m = env->GetMethodID(cls, "luaCommand", "(Ljava/lang/String;)Ljava/lang/String;");
    jstring arg = env->NewStringUTF(cmd);
    jstring res = m ? static_cast<jstring>(env->CallObjectMethod(activity, m, arg)) : nullptr;
    if (res != nullptr) {
      const char* s = env->GetStringUTFChars(res, nullptr);
      out = s;
      env->ReleaseStringUTFChars(res, s);
      env->DeleteLocalRef(res);
    }
    env->DeleteLocalRef(arg);
    env->DeleteLocalRef(cls);
    env->DeleteLocalRef(activity);
  }
  lua_pushstring(L, out.c_str());
  return 1;
}
#else
static int lua_android_command(lua_State* L) { lua_pushstring(L, ""); return 1; }
#endif
static void register_android_command(lua_State* L) {
  int top = lua_gettop(L);
  lua_getglobal(L, "sol");
  if (lua_istable(L, -1)) {
    lua_getfield(L, -1, "main");
    if (lua_istable(L, -1)) {
      lua_pushcfunction(L, lua_android_command);
      lua_setfield(L, -2, "android_command");
    }
  }
  lua_settop(L, top);
}
// Keeps the 4:3 viewport centered whenever the real surface size changes (start, rotation, split screen).
// ---- touch / gamepad -> game commands (indexes follow Solarus::GameCommand: action, attack, item 1, item 2,
// pause, right, up, left, down). Commands bypass the keyboard, so nothing can stay stuck on a key.
static std::mutex g_cmd_mutex;
static std::vector<std::pair<int, bool>> g_cmd_queue;
static bool g_desired[9] = {false, false, false, false, false, false, false, false, false};
static void push_command(int cmd, bool down) {
  std::lock_guard<std::mutex> lock(g_cmd_mutex);
  g_cmd_queue.emplace_back(cmd, down);
}
// Runs on the game thread once per frame. 'gameplay' is true while the hero is controllable.
static void apply_commands(Solarus::Game* game, bool gameplay) {
  std::vector<std::pair<int, bool>> pending;
  { std::lock_guard<std::mutex> lock(g_cmd_mutex); pending.swap(g_cmd_queue); }
#ifndef __ANDROID__
  // Host test hook: lines like "up 1" / "up 0" in the file named by ZELDO_CMD_FILE.
  if (const char* path = getenv("ZELDO_CMD_FILE")) {
    static const char* names[9] = {"action", "attack", "item_1", "item_2", "pause", "right", "up", "left", "down"};
    if (FILE* f = fopen(path, "r")) {
      char name[16]; int v;
      while (fscanf(f, "%15s %d", name, &v) == 2) for (int i = 0; i < 9; ++i) if (!strcmp(name, names[i])) pending.emplace_back(i, v != 0);
      fclose(f); remove(path);
    }
  }
#endif
  if (game == nullptr) {
    for (const auto& p : pending) { if (p.first < 0) { for (bool& d : g_desired) d = false; } else if (p.first < 9) g_desired[p.first] = p.second; }
    return;
  }
  Solarus::GameCommands& commands = game->get_commands();
  // Events are applied in order, so a very short tap (press and release queued in the same frame) still
  // reaches the game as a press followed by a release.
  for (const auto& p : pending) {
    if (p.first < 0) { for (bool& d : g_desired) d = false; continue; }
    if (p.first >= 9) continue;
    g_desired[p.first] = p.second;
    const Solarus::GameCommand command = static_cast<Solarus::GameCommand>(p.first);
    if (commands.is_command_pressed(command) == p.second) continue;
    if (p.second) commands.game_command_pressed(command); else commands.game_command_released(command);
  }
  // Directions are enforced every frame while playing: whatever the source, the hero only walks where the
  // player is actually pushing.
  if (gameplay) {
    for (int i = 5; i < 9; ++i) {
      const Solarus::GameCommand command = static_cast<Solarus::GameCommand>(i);
      if (commands.is_command_pressed(command) == g_desired[i]) continue;
      if (g_desired[i]) commands.game_command_pressed(command); else commands.game_command_released(command);
    }
  }
#ifndef __ANDROID__
  if (!pending.empty() && getenv("ZELDO_TRACE")) fprintf(stderr, "ZELDO_CMDS %zu\n", pending.size());
#endif
}
static void fit_viewport() {
  static int last_w = 0, last_h = 0;
  SDL_Window* window = SDL_GL_GetCurrentWindow();
  if (window == nullptr) return;
  int w = 0, h = 0;
  SDL_GL_GetDrawableSize(window, &w, &h);
  if (w > 0 && h > 0 && (w != last_w || h != last_h)) {
    last_w = w; last_h = h;
    Solarus::Video::on_window_resized(Solarus::Size(w, h));
  }
}
// True while a menu that handles direct touch is displayed (see scripts/menus/lib/touch.lua).
static bool mouse_menu_active(Solarus::LuaContext& ctx) {
  lua_State* L = ctx.get_internal_state();
  const char* code = "local ok, t = pcall(require, 'scripts/menus/lib/touch') return ok and t.is_active()";
  int top = lua_gettop(L);
  bool result = luaL_loadstring(L, code) == 0 && lua_pcall(L, 0, 1, 0) == 0 && lua_toboolean(L, -1);
  lua_settop(L, top);
  return result;
}
static std::atomic<bool> g_mouse_menu{false};
static void android_frame(Solarus::MainLoop& loop, Solarus::Game* game) {
  fit_viewport();
  static bool joypad_off = false;
  if (!joypad_off) { joypad_off = true; Solarus::InputEvent::set_joypad_enabled(false); }
  static int tick = 0;
  static bool registered = false;
  if (!registered) { registered = true; register_android_command(loop.get_lua_context().get_internal_state()); }
  if ((tick++ % 6) == 0) {
    if (game == nullptr) g_main_menu = main_menu_visible(loop.get_lua_context());
    g_mouse_menu = mouse_menu_active(loop.get_lua_context());
  }
  if (game != nullptr) g_main_menu = false;
  static Uint32 last = 0;
  int st = 0;
  bool free_hero = false;
  if (game != nullptr) {
    st = 1;
    bool frozen = false;
    if (game->get_hero() != nullptr) {
      const std::string name = game->get_hero()->get_state_name();
      frozen = name == "frozen";
      free_hero = name == "free" && !game->is_dialog_enabled() && !game->is_suspended_by_script();
    }
    // Map transitions keep the controls, so a held direction is not dropped at doors.
    if (game->is_paused() || game->is_dialog_enabled() || game->is_suspended_by_script() || frozen) st = 2;
  }
  g_state = st | (g_main_menu ? 4 : 0) | (g_mouse_menu ? 8 : 0);
  apply_commands(game, st == 1);
#ifndef __ANDROID__
  static int shown = -1;  // host test only: trace the state seen by the Java overlay
  if (shown != g_state && getenv("ZELDO_TRACE")) { shown = g_state; fprintf(stderr, "ZELDO_STATE %d\n", shown); }
#endif
  // Autosave only when the hero is idle and controllable (never during game over or cutscenes).
  if (free_hero && (g_save.exchange(false) || SDL_GetTicks() - last > 60000)) {
    last = SDL_GetTicks();
    game->get_savegame().save();
  }
}
#ifdef __ANDROID__
#include <jni.h>
extern "C" JNIEXPORT jint JNICALL Java_thesoim_zeldo_chapter2_GameActivity_nativeState(JNIEnv*, jclass) { return g_state; }
extern "C" JNIEXPORT void JNICALL Java_thesoim_zeldo_chapter2_GameActivity_nativeCommand(JNIEnv*, jclass, jint cmd, jboolean down) { push_command(cmd, down != JNI_FALSE); }
// A tap in a menu: becomes a mouse click that Solarus converts to quest coordinates for the menu's on_mouse_pressed.
extern "C" JNIEXPORT void JNICALL Java_thesoim_zeldo_chapter2_GameActivity_nativeTap(JNIEnv*, jclass, jfloat nx, jfloat ny) {
  SDL_Window* window = SDL_GetWindowFromID(1);
  if (window == nullptr) return;
  int w = 0, h = 0;
  SDL_GL_GetDrawableSize(window, &w, &h);
  SDL_Event e;
  SDL_zero(e);
  e.button.windowID = SDL_GetWindowID(window);
  e.button.button = SDL_BUTTON_LEFT;
  e.button.clicks = 1;
  e.button.x = static_cast<int>(nx * w);
  e.button.y = static_cast<int>(ny * h);
  e.type = SDL_MOUSEBUTTONDOWN; e.button.state = SDL_PRESSED; SDL_PushEvent(&e);
  e.type = SDL_MOUSEBUTTONUP; e.button.state = SDL_RELEASED; SDL_PushEvent(&e);
}
extern "C" JNIEXPORT void JNICALL Java_thesoim_zeldo_chapter2_GameActivity_nativeSave(JNIEnv*, jclass) {
  g_save = true;
  for (int i = 0; i < 30 && g_save && (g_state & 3) != 0; ++i) SDL_Delay(10);
}
#endif
