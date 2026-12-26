// Copyright (c) 2026 Belkis Aslani
// SPDX-License-Identifier: Apache-2.0
package io.github.beko2210.phonehand;

import android.accessibilityservice.AccessibilityServiceInfo;
import android.app.ActivityManager;
import android.app.ApplicationExitInfo;
import android.app.Instrumentation;
import android.app.KeyguardManager;
import android.app.UiAutomation;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.Region;
import android.hardware.display.DisplayManager;
import android.media.AudioManager;
import android.net.LocalServerSocket;
import android.net.LocalSocket;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.os.PowerManager;
import android.os.Process;
import android.os.SystemClock;
import android.util.DisplayMetrics;
import android.view.Display;
import android.view.InputDevice;
import android.view.KeyCharacterMap;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * The hand and eye on the phone: stays running, reads the screen in milliseconds and waits for
 * what the screen itself reports instead of sleeping. One JSON object per line in, one per line out.
 *
 * It touches only the apps named at the start ("allow"); any other app in front refuses the touch. The socket has a new random
 * name every time, only adb (shell or root) may connect to it, and every connection has to name the token from the start first:
 * no other app on the phone can take its place or speak to it.
 */
public class Hand extends Instrumentation {
    private static final long QUIET_MS = 120, SETTLE_MAX_MS = 1500, PATIENCE_MS = 5000, HUNG_MS = 2000, AWAY_MS = 1500, COVERED_MS = 1500, PLACED_MS = 1000,
            LATE_MS = 200, TURN_MS = 600, AWAKE_MS = 120_000, PRESS_MAX_MS = 350, STOOD_MS = 500;

    private static final Set<String> TOUCHES = new HashSet<>(Arrays.asList("tap", "longtap", "swipe", "type", "key"));

    // QUIET_MS is a little more than the 100 ms for which Android itself holds back repeated changes
    private final Object changed = new Object();
    private volatile long lastEvent, lastClick;
    /** Apps that have told of a click before; not every app does. */
    private final Set<String> clickers = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private String token, name;
    private Set<String> allowed;
    /** System screens that a command may name with "also"; no others. */
    private Set<String> also;
    private UiAutomation ui;
    /** One command at a time, whichever connection it comes from. */
    private final Object turn = new Object();
    /** The app did not answer while the last command looked at it. */
    private boolean hung;
    private long lastExit = System.currentTimeMillis();
    private String exit;
    private int rotation;
    /** Keeps the screen on while a command runs and for two minutes after, in which the next one is thought about. */
    private PowerManager.WakeLock awake;
    /** A person touched the glass: nothing is touched any more until "resume". */
    private volatile boolean human;
    /** Whether the glass can be watched for that. */
    private volatile boolean brake;
    private final ExecutorService asking = Executors.newCachedThreadPool();
    private long lastTurn = -TURN_MS;
    /** Where the app in front was at the last look, and since when. */
    private Rect stood;
    private long stoodSince;
    /** The app of the last touch. */
    private String touched;

    @Override
    public void onCreate(Bundle arguments) {
        super.onCreate(arguments);
        token = arguments.getString("token", "");
        name = arguments.getString("name", "");
        allowed = new HashSet<>(Arrays.asList(arguments.getString("allow", "").split(",")));
        also = new HashSet<>(Arrays.asList(arguments.getString("also", "").split(",")));
        start();
    }

    @Override
    public void onStart() {
        // a screen reader under test keeps running
        ui = getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES);
        AccessibilityServiceInfo info = ui.getServiceInfo();
        info.eventTypes = AccessibilityEvent.TYPES_ALL_MASK;
        info.flags |= AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
                | AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS | AccessibilityServiceInfo.FLAG_INCLUDE_NOT_IMPORTANT_VIEWS;
        info.notificationTimeout = 0;
        ui.setServiceInfo(info);
        ui.setOnAccessibilityEventListener(event -> {
            synchronized (changed) {
                lastEvent = SystemClock.uptimeMillis();
                int type = event.getEventType();
                if ((type == AccessibilityEvent.TYPE_VIEW_CLICKED || type == AccessibilityEvent.TYPE_VIEW_LONG_CLICKED)
                        && ours(string(event.getPackageName()))) {
                    lastClick = event.getEventTime(); // it may be told late
                    clickers.add(string(event.getPackageName()));
                }
                changed.notifyAll();
            }
        });
        new Thread(this::watchGlass).start();
        awake = getContext().getSystemService(PowerManager.class).newWakeLock(PowerManager.SCREEN_BRIGHT_WAKE_LOCK, "phone-hand:awake");
        awake.setReferenceCounted(false);
        rotation = rotation();
        getContext().getSystemService(DisplayManager.class).registerDisplayListener(new DisplayManager.DisplayListener() {
            @Override public void onDisplayAdded(int id) { }
            @Override public void onDisplayRemoved(int id) { }
            @Override public void onDisplayChanged(int id) { turning(); }
        }, new Handler(Looper.getMainLooper()));
        if (token.length() < 16 || name.length() < 16) {
            finish(1, new Bundle());
            return;
        }
        try (LocalServerSocket server = new LocalServerSocket(name)) {
            while (true) {
                LocalSocket socket = server.accept();
                // on its own thread: a connection that broke or never speaks must not keep the next one waiting
                new Thread(() -> {
                    try (LocalSocket s = socket) {
                        if (!serve(s)) finish(0, new Bundle());
                    } catch (java.io.IOException e) {
                        // the other end went away
                    }
                }).start();
            }
        } catch (java.io.IOException e) {
            android.util.Log.e("PhoneHand", "no socket", e);
        }
        finish(0, new Bundle());
    }

    /** What the glass itself reports. The touches of this helper are not among it, so whatever comes is a person's finger. */
    private void watchGlass() {
        // -qq means the same as -q and tells hand.py which one is ours, to end it
        try (BufferedReader in = new BufferedReader(new InputStreamReader(
                new ParcelFileDescriptor.AutoCloseInputStream(ui.executeShellCommand("getevent -qq"))))) {
            brake = true;
            for (String line; (line = in.readLine()) != null; ) {
                // ABS_MT_TRACKING_ID: a finger came down, or with ffffffff went away
                if (line.contains(": 0003 0039 ") && !line.endsWith("ffffffff")) human = true;
            }
        } catch (java.io.IOException | RuntimeException e) {
            android.util.Log.e("PhoneHand", "cannot watch the glass", e);
        }
        brake = false;
    }

    /** False once the other end asked to stop. */
    private boolean serve(LocalSocket socket) throws java.io.IOException {
        int uid = socket.getPeerCredentials().getUid();
        if (uid != Process.SHELL_UID && uid != Process.ROOT_UID) return true;
        BufferedReader in = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
        DataOutputStream out = new DataOutputStream(new java.io.BufferedOutputStream(socket.getOutputStream(), 1 << 16));
        if (!token.equals(in.readLine())) return true;
        for (String line; (line = in.readLine()) != null; ) {
            long start = SystemClock.uptimeMillis();
            JSONObject answer = new JSONObject();
            byte[] picture = null;
            boolean stop = false;
            synchronized (turn) {
                hung = false;
                String command = "";
                try {
                    JSONObject c = new JSONObject(line);
                    command = c.getString("do");
                    awake.acquire(c.optLong("timeout", 0) + AWAKE_MS);
                    stop = "stop".equals(command);
                    if ("shot".equals(command)) {
                        picture = shot(c);
                        answer.put("bytes", picture.length);
                    } else if (!stop) {
                        answer = run(c);
                    }
                    if (!answer.has("ok")) answer.put("ok", true);
                } catch (Exception e) {
                    answer = new JSONObject();
                    put(answer, "ok", false);
                    put(answer, "why", e instanceof Refused ? "refused" : "error");
                    put(answer, "error", String.valueOf(e.getMessage() == null ? e : e.getMessage()));
                    if (e instanceof Refused) put(answer, "trouble", ((Refused) e).trouble);
                }
                if (!answer.has("trouble") && (!answer.optBoolean("ok") || TOUCHES.contains(command))) {
                    try {
                        String trouble = trouble();
                        if (trouble != null) put(answer, "trouble", trouble);
                    } catch (InterruptedException e) {
                        put(answer, "trouble", "changing");
                    }
                }
            }
            put(answer, "ms", SystemClock.uptimeMillis() - start);
            out.write((answer.toString() + "\n").getBytes(StandardCharsets.UTF_8));
            if (picture != null) out.write(picture);
            out.flush();
            if (stop) return false;
        }
        return true;
    }

    private static void put(JSONObject o, String key, Object value) {
        try {
            o.put(key, value);
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }

    private static class Refused extends Exception {
        final String trouble;
        /** No window can be read at that place: so it is only for a moment, between two of them. */
        boolean passing;

        Refused(String message, String trouble) {
            super(message);
            this.trouble = trouble;
        }
    }

    private JSONObject run(JSONObject c) throws Exception {
        JSONObject answer = new JSONObject();
        long timeout = c.optLong("timeout", 5000);
        switch (c.getString("do")) {
            case "top":
                return answer.put("package", front()).put("brake", brake);
            case "resume":
                human = false;
                return answer;
            case "tree": {
                if (c.optBoolean("settle", true)) settle(c);
                JSONArray all = new JSONArray();
                for (Node n : read(c)) all.put(n.json());
                return answer.put("package", front()).put("nodes", all);
            }
            case "find": {
                Node n = await(c, timeout);
                // somebody may touch the place that is told here
                for (long s = SystemClock.uptimeMillis(); n != null && timeout > 0 && sliding() && SystemClock.uptimeMillis() - s < PLACED_MS; ) {
                    awaitChange(50);
                    n = await(c, timeout);
                }
                return n == null ? answer.put("ok", false).put("why", "missing") : answer.put("node", n.json());
            }
            case "gone": {
                long end = SystemClock.uptimeMillis() + timeout;
                while (find(c) != null) {
                    if (SystemClock.uptimeMillis() >= end) return answer.put("ok", false).put("why", "still there");
                    awaitChange(100);
                }
                return answer;
            }
            case "tap":
            case "longtap": {
                boolean place = c.has("x");
                if (place && turning()) throw new Refused("the phone turned: look again, the places have changed", "changing");
                Node n = awaitTouchable(c, timeout);
                if (n == null && !hung) mayTouch(c); // another app in front is said as such
                if (n == null) return answer.put("ok", false).put("why", "missing");
                boolean held = c.getString("do").equals("longtap");
                int times = c.optInt("times", 1);
                long before = SystemClock.uptimeMillis();
                for (int i = 0; i < times; i++) {
                    try {
                        mayTouch(c, n.box.exactCenterX(), n.box.exactCenterY());
                        gesture(c, n.box.exactCenterX(), n.box.exactCenterY(), n.box.exactCenterX(), n.box.exactCenterY(),
                                held ? c.optLong("hold", 700) : 40);
                    } catch (Refused e) {
                        // something came under the finger, for example because the phone turned. A short touch that is taken back
                        // pressed nothing: look again, which refuses what stays there. A long one may have worked already.
                        if (held || place || i > 0 || SystemClock.uptimeMillis() >= before + timeout) throw e;
                        n = awaitTouchable(c, timeout);
                        if (n == null) return answer.put("ok", false).put("why", "missing");
                        i--;
                        continue;
                    }
                    if (i + 1 < times) SystemClock.sleep(c.optLong("gap", 60));
                }
                if (c.optBoolean("settle", true)) settle(c);
                arrived(c, n, before);
                // "clicked": the app itself said so; not every app does, so false alone means nothing
                answer.put("clicked", lastClick >= before).put("node", n.json());
                if (lastClick < before && turning()) {
                    return answer.put("ok", false).put("why", "the phone turned during the touch, which may not have arrived: look again")
                            .put("trouble", "changing");
                }
                if (lastClick < before && !place) {
                    // an app drops a touch without a word when it moves the button meanwhile
                    forget();
                    Node now = find(c);
                    // a field that has the focus now took the touch, and moved to make room for the keyboard
                    // and one in another window is not the one that was touched: a menu entry often opens a window with its own name
                    boolean moved = now != null && now.info.getWindowId() == n.info.getWindowId() && !now.box.equals(n.box) && !(now.info.isEditable() && now.info.isFocused());
                    for (long t; moved && lastClick < before && (t = SystemClock.uptimeMillis()) < before + PLACED_MS; ) {
                        awaitChange(before + PLACED_MS - t);
                    }
                    if (lastClick >= before) return answer.put("clicked", true);
                    if (moved) {
                        String why = "it moved during the touch, which may not have arrived: look again";
                        // an app that never tells of clicks may well have taken it, and doing it twice can be worse than not at all
                        if (!clickers.contains(string(n.info.getPackageName()))) return answer.put("unsure", why);
                        return answer.put("ok", false).put("why", why).put("trouble", "changing");
                    }
                }
                return answer;
            }
            case "swipe": {
                mayTouch(c);
                for (long s = SystemClock.uptimeMillis(); sliding() && SystemClock.uptimeMillis() - s < PLACED_MS; ) awaitChange(50);
                if (turning()) throw new Refused("the phone turned: look again, the places have changed", "changing");
                mayTouch(c, (float) c.getDouble("x1"), (float) c.getDouble("y1"));
                gesture(c, (float) c.getDouble("x1"), (float) c.getDouble("y1"), (float) c.getDouble("x2"), (float) c.getDouble("y2"),
                        c.optLong("hold", 250));
                if (c.optBoolean("settle", true)) settle(c);
                return answer;
            }
            case "type": {
                mayTouch(c);
                AccessibilityNodeInfo field;
                if (c.has("target") || c.has("part") || c.has("id") || c.has("type")) {
                    // into the field that is meant, even if the focus jumps to another one meanwhile
                    Node n = await(c, timeout);
                    if (n == null) return answer.put("ok", false).put("why", "missing");
                    field = n.info;
                    if (!field.isFocused()) field.performAction(AccessibilityNodeInfo.ACTION_FOCUS);
                    if (c.optBoolean("keys") && !(field.refresh() && field.isFocused())) {
                        return answer.put("ok", false).put("why", "the field did not get the focus");
                    }
                } else {
                    field = ui.findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
                    if (field == null) return answer.put("ok", false).put("why", "no field has the focus");
                }
                // looking for the field took time: is it still allowed, and is it a field of an allowed app at all?
                mayWrite(c, field);
                String text = c.getString("text");
                KeyEvent[] keys = c.optBoolean("keys") ? KeyCharacterMap.load(KeyCharacterMap.VIRTUAL_KEYBOARD)
                        .getEvents(text.toCharArray()) : null;
                if (keys != null) {
                    for (KeyEvent k : keys) {
                        // keys go to whatever has the focus, which may change in the middle of a word
                        if (k.getAction() == KeyEvent.ACTION_DOWN) {
                            mayWrite(c, field);
                            if (!field.equals(ui.findFocus(AccessibilityNodeInfo.FOCUS_INPUT))) {
                                throw new Refused("the focus left the field", "changing");
                            }
                        }
                        ui.injectInputEvent(k, true);
                    }
                } else {
                    Bundle b = new Bundle();
                    b.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text);
                    if (!field.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, b)) {
                        return answer.put("ok", false).put("why", "the field takes no text");
                    }
                }
                settle(c);
                // what the field shows now; an app may have changed it
                if (!field.isPassword() && field.refresh()) answer.put("text", string(field.getText()));
                return answer;
            }
            case "apps": {
                JSONArray apps = new JSONArray();
                for (ResolveInfo r : icons()) {
                    if (ours(r.activityInfo.packageName)) apps.put(new JSONObject().put("name", label(r)).put("package", r.activityInfo.packageName));
                }
                return answer.put("apps", apps);
            }
            case "open":
                return open(c.getString("name"), timeout, answer);
            case "key": {
                int code = KeyEvent.keyCodeFromString("KEYCODE_" + c.getString("key"));
                if (code == KeyEvent.KEYCODE_UNKNOWN) throw new IllegalArgumentException("unknown key");
                // Home leaves the app and touches nothing in another one
                if (code == KeyEvent.KEYCODE_HOME) stopped();
                else mayTouch(c);
                press(code);
                if (c.optBoolean("settle", true)) settle(c);
                return answer;
            }
            case "settle":
                String busy = settle(c);
                answer.put("quiet", busy == null);
                return "loading".equals(busy) ? answer.put("loading", true) : answer;
            default:
                throw new IllegalArgumentException("unknown: " + c.getString("do"));
        }
    }

    /** Every app a person could open from the home screen. */
    private List<ResolveInfo> icons() {
        return getContext().getPackageManager().queryIntentActivities(
                new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0);
    }

    private String label(ResolveInfo r) {
        return String.valueOf(r.loadLabel(getContext().getPackageManager())).trim();
    }

    /** Starts an app by the name under its icon (or its package) and waits until it is in front. */
    private JSONObject open(String name, long timeout, JSONObject answer) throws Exception {
        stopped();
        ActivityInfo app = null;
        for (ResolveInfo r : icons()) {
            if (!name.equalsIgnoreCase(label(r)) && !name.equals(r.activityInfo.packageName)) continue;
            if (app != null && !app.packageName.equals(r.activityInfo.packageName)) {
                return answer.put("ok", false).put("why", "several apps have that name: " + app.packageName + ", "
                        + r.activityInfo.packageName);
            }
            if (app == null) app = r.activityInfo;
        }
        if (app == null) return answer.put("ok", false).put("why", "no app with that name");
        if (!ours(app.packageName)) throw new Refused("not allowed: " + app.packageName, "other app");
        // through the shell, because Android lets no app in the background open another one
        try (java.io.InputStream done = new ParcelFileDescriptor.AutoCloseInputStream(
                ui.executeShellCommand("am start -n " + app.packageName + "/" + app.name))) {
            while (done.read() >= 0) { }
        }
        for (long end = SystemClock.uptimeMillis() + timeout; !front().equals(app.packageName); awaitChange(100)) {
            if (SystemClock.uptimeMillis() >= end) return answer.put("ok", false).put("why", "it did not come to the front");
        }
        touched = app.packageName;
        settle(new JSONObject());
        return answer.put("package", app.packageName);
    }

    // ---- Eye ---------------------------------------------------------------------------------

    private static class Node {
        AccessibilityNodeInfo info;
        String pack, text, desc, hint, id, type;
        Rect box;
        int flags, depth;
        /** Where Android says it is does not fit the window: it does so for a moment while windows move or turn. */
        boolean astray;

        JSONObject json() throws JSONException {
            JSONObject o = new JSONObject().put("package", pack).put("text", text).put("desc", desc).put("id", id).put("type", type)
                    .put("box", new JSONArray(new int[] {box.left, box.top, box.right, box.bottom})).put("depth", depth);
            JSONArray f = new JSONArray();
            String[] names = {"clickable", "long", "checkable", "checked", "enabled", "scrollable", "selected", "focused", "password"};
            for (int i = 0; i < names.length; i++) if ((flags & 1 << i) != 0) f.put(names[i]);
            if (!hint.isEmpty()) o.put("hint", hint);
            return o.put("is", f);
        }
    }

    /** What the allowed apps show, front window first. Other apps, notifications and the keyboard are never read. */
    private List<Node> read(JSONObject c) {
        // a hanging app is noticed here, before one of its many parts is asked
        active();
        boolean system = c.optBoolean("system") || c.has("also");
        List<Node> found = new ArrayList<>();
        for (AccessibilityWindowInfo window : ui.getWindows()) {
            if (!system && window.getType() != AccessibilityWindowInfo.TYPE_APPLICATION) continue;
            AccessibilityNodeInfo root = answered(window::getRoot);
            if (root == null || !mine(c, string(root.getPackageName()))) continue;
            int first = found.size();
            walk(root, 0, found);
            Rect frame = new Rect(), box = new Rect();
            window.getBoundsInScreen(frame);
            root.getBoundsInScreen(box);
            boolean astray = Math.abs(frame.left - box.left) > 8 || Math.abs(frame.top - box.top) > 8
                    || Math.abs(frame.right - box.right) > 8 || Math.abs(frame.bottom - box.bottom) > 8;
            for (Node n : found.subList(first, found.size())) n.astray = astray;
        }
        return found;
    }

    private void walk(AccessibilityNodeInfo info, int depth, List<Node> found) {
        if (!info.isVisibleToUser()) return;
        Node n = new Node();
        n.info = info;
        n.pack = string(info.getPackageName());
        n.hint = string(info.getHintText());
        n.text = string(info.getText());
        // some apps report the hint of an empty field as its text
        if (info.isShowingHintText() || !n.hint.isEmpty() && n.text.equals(n.hint)) n.text = "";
        n.desc = string(info.getContentDescription());
        String id = info.getViewIdResourceName();
        n.id = id == null ? "" : id.substring(id.indexOf('/') + 1);
        String type = string(info.getClassName());
        n.type = type.substring(type.lastIndexOf('.') + 1);
        n.box = new Rect();
        info.getBoundsInScreen(n.box);
        boolean[] is = {info.isClickable(), info.isLongClickable(), info.isCheckable(), info.isChecked(), info.isEnabled(),
                info.isScrollable(), info.isSelected(), info.isFocused(), info.isPassword()};
        for (int i = 0; i < is.length; i++) if (is[i]) n.flags |= 1 << i;
        n.depth = depth;
        if (!n.box.isEmpty()) found.add(n);
        for (int i = 0; i < info.getChildCount() && !hung; i++) {
            int at = i;
            AccessibilityNodeInfo child = answered(() -> info.getChild(at));
            if (child != null) walk(child, depth + 1, found);
        }
    }

    /** An app that hangs lets every question run into Android's own timeout of 5 s: after the first one it is not asked again. */
    private AccessibilityNodeInfo answered(java.util.function.Supplier<AccessibilityNodeInfo> question) {
        if (hung) return null;
        long start = SystemClock.uptimeMillis();
        AccessibilityNodeInfo answer = question.get();
        if (answer == null && SystemClock.uptimeMillis() - start > HUNG_MS) hung = true;
        return answer;
    }

    /** The app in front, asked from another thread, because this one would be held for those 5 s. */
    private AccessibilityNodeInfo active() {
        if (hung) return null;
        try {
            return asking.submit(() -> ui.getRootInActiveWindow()).get(HUNG_MS, TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            hung = true;
            return null;
        } catch (InterruptedException | java.util.concurrent.ExecutionException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Without zero-width spaces, which some apps put into long names to break them nicely. */
    private static String string(CharSequence s) {
        return s == null ? "" : s.toString().replace("​", "");
    }

    /** "x", "y": that very place, for a touch; "target": text, description, hint or id, alternatives with "|"; "id", "type": only nodes with that id or type; "index": the n-th match. */
    private Node find(JSONObject c) {
        if (c.has("x") && TOUCHES.contains(c.optString("do"))) {
            Node place = new Node();
            place.pack = front();
            place.text = place.desc = place.hint = place.id = place.type = "";
            place.box = new Rect(c.optInt("x"), c.optInt("y"), c.optInt("x") + 1, c.optInt("y") + 1);
            place.astray = sliding();
            return place;
        }
        List<String> wanted = Arrays.asList(c.optString("target").split("\\|"));
        String id = c.optString("id");
        String type = c.optString("type");
        String part = c.optString("part");
        int index = c.optInt("index", 0);
        for (Node n : read(c)) {
            if (!id.isEmpty() && !id.equals(n.id) || !type.isEmpty() && !type.equals(n.type)) continue;
            boolean hit = c.has("part") ? n.text.contains(part) || n.desc.contains(part) || n.hint.contains(part)
                    : !c.has("target") || wanted.contains(n.text) || wanted.contains(n.desc) || wanted.contains(n.hint) || wanted.contains(n.id)
                    || lineOf(n, wanted);
            if (hit && index-- == 0) return n;
        }
        return null;
    }

    private static boolean lineOf(Node n, List<String> wanted) {
        for (String line : (n.text + "\n" + n.desc).split("\n")) if (!line.isEmpty() && wanted.contains(line)) return true;
        return false;
    }

    private Node await(JSONObject c, long timeout) throws InterruptedException {
        long start = SystemClock.uptimeMillis(), end = start + timeout, mine = start;
        boolean touch = TOUCHES.contains(c.optString("do"));
        while (true) {
            Node n = find(c);
            long now = SystemClock.uptimeMillis();
            if (n != null || now >= end) return n;
            // it may only be busy for the moment
            hung = false;
            // not there because another app is: a touch gives up soon, the caller says why
            String front = touch ? front() : "";
            if (front.isEmpty() || mine(c, front)) mine = now;
            else if (now - mine >= AWAY_MS) return null;
            if (!hung) awaitChange(100);
        }
    }

    /** The node once it stands still: a tap on a row that is still sliding in would hit its neighbour. */
    private Node awaitStill(JSONObject c, long timeout) throws InterruptedException {
        long start = SystemClock.uptimeMillis(), end = start + timeout;
        Node before = await(c, timeout);
        while (before != null) {
            SystemClock.sleep(32);
            // while a window slides in, Android's cache still has the old place
            forget();
            Node n = find(c);
            // some small windows never fit exactly, so this does not wait for ever
            boolean placed = n != null && !turning() && (!n.astray && !sliding() || SystemClock.uptimeMillis() - start > PLACED_MS);
            if (placed && n.box.equals(before.box)) return n;
            if (SystemClock.uptimeMillis() >= end) return null;
            before = n != null ? n : await(c, end - SystemClock.uptimeMillis());
        }
        return null;
    }

    /** Still and with nothing over it. While the phone turns, a system window covers the app for a moment: that one is waited for. */
    private Node awaitTouchable(JSONObject c, long timeout) throws Exception {
        long covered = 0, end = SystemClock.uptimeMillis() + timeout;
        while (true) {
            Node n = awaitStill(c, timeout);
            if (n == null) return null;
            mayTouch(c);
            try {
                mayTouch(c, n.box.exactCenterX(), n.box.exactCenterY());
                return n;
            } catch (Refused e) {
                long now = SystemClock.uptimeMillis();
                if (covered == 0) covered = now;
                if (now >= (e.passing ? end : covered + COVERED_MS)) throw e;
                awaitChange(50);
            }
        }
    }

    /** Makes the next look ask the app itself: Android's cache still shows the old page while an app is too busy to report. */
    private void forget() {
        if (Build.VERSION.SDK_INT >= 34) ui.clearCache();
        else ui.setServiceInfo(ui.getServiceInfo());
    }

    private void press(int code) {
        long now = SystemClock.uptimeMillis();
        for (int action : new int[] {KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP}) {
            ui.injectInputEvent(new KeyEvent(now, now, action, code, 0, 0, KeyCharacterMap.VIRTUAL_KEYBOARD, 0, 0,
                    InputDevice.SOURCE_KEYBOARD), true);
        }
    }

    private void awaitChange(long max) throws InterruptedException {
        synchronized (changed) {
            changed.wait(max);
        }
    }

    /**
     * Waits until the screen reported nothing for a moment and the app is not loading. Null at rest, "busy" when it kept
     * changing (a film), "loading" when it still loads after "patience" ms, "hung" when the app does not answer.
     */
    private String settle(JSONObject c) throws InterruptedException {
        long start = SystemClock.uptimeMillis();
        long patience = c.optLong("patience", PATIENCE_MS);
        long busyUntil = start;
        boolean loading = false;
        while (true) {
            long now = SystemClock.uptimeMillis();
            long quiet = now - Math.max(lastEvent, busyUntil);
            if (quiet >= QUIET_MS || loading || now - start >= SETTLE_MAX_MS) {
                loading = loading();
                if (hung && SystemClock.uptimeMillis() - start < patience) {
                    hung = false; // it may only be busy for the moment
                    continue;
                }
                if (hung) return "hung";
                // the app was too busy to answer, or changed meanwhile: what it was doing is only about to show
                long looked = SystemClock.uptimeMillis();
                if (!loading && (looked - now > QUIET_MS || lastEvent > now) && looked - start < SETTLE_MAX_MS) {
                    busyUntil = looked;
                    continue;
                }
                if (!loading && (turning() || sliding()) && looked - start < SETTLE_MAX_MS) {
                    awaitChange(50);
                    continue;
                }
                if (!loading) return quiet >= QUIET_MS ? null : "busy";
                if (now - start >= patience) return "loading";
                awaitChange(100);
            } else {
                SystemClock.sleep(Math.max(1, QUIET_MS - quiet));
            }
        }
    }

    /** The keyboard, or something it shows, hides most of the app: then nothing of the app can be read. */
    private boolean keyboardOverAll() {
        DisplayMetrics screen = new DisplayMetrics();
        display().getRealMetrics(screen);
        for (AccessibilityWindowInfo window : ui.getWindows()) {
            if (window.getType() != AccessibilityWindowInfo.TYPE_INPUT_METHOD) continue;
            Rect box = new Rect();
            window.getBoundsInScreen(box);
            if (box.width() * box.height() > screen.widthPixels * screen.heightPixels * 6 / 10) return true;
        }
        return false;
    }

    /**
     * The app in front reaches over the edge of the screen or was elsewhere a moment ago: it is still coming in, and so all
     * places are wrong. A tablet reported a window 24 pixels off for 0.2 s, without a change, before it was in its place,
     * a phone a wrong place for 0.4 s.
     */
    private boolean sliding() {
        forget();
        AccessibilityNodeInfo root = active();
        if (root == null || !ours(string(root.getPackageName()))) {
            stood = null;
            return false;
        }
        Rect box = new Rect();
        root.getBoundsInScreen(box);
        long now = SystemClock.uptimeMillis();
        if (!box.equals(stood)) stoodSince = now;
        stood = box;
        DisplayMetrics screen = new DisplayMetrics();
        display().getRealMetrics(screen);
        // while it comes in it is smaller or shifted: one that fills the screen exactly is in its place
        if (box.equals(new Rect(0, 0, screen.widthPixels, screen.heightPixels))) return false;
        if (now - stoodSince < STOOD_MS) return true;
        return box.left < 0 || box.top < 0 || box.right > screen.widthPixels || box.bottom > screen.heightPixels;
    }

    /** The allowed app in front shows a turning wheel, or nothing at all yet. */
    private boolean loading() {
        forget();
        AccessibilityNodeInfo root = active();
        if (root == null || !ours(string(root.getPackageName()))) return false;
        boolean[] seen = new boolean[2];
        look(root, seen);
        return seen[0] || !seen[1] && !keyboardOverAll();
    }

    /** seen[0]: a progress bar without an end; seen[1]: something to read or to touch. */
    private void look(AccessibilityNodeInfo info, boolean[] seen) {
        if (!info.isVisibleToUser() || seen[0]) return;
        if (string(info.getClassName()).endsWith("ProgressBar")) {
            AccessibilityNodeInfo.RangeInfo range = info.getRangeInfo();
            if (range == null || range.getMin() == range.getMax()) seen[0] = true;
        } else if (info.isClickable() || info.getText() != null || info.getContentDescription() != null) {
            seen[1] = true;
        }
        for (int i = 0; i < info.getChildCount() && !hung; i++) {
            int at = i;
            AccessibilityNodeInfo child = answered(() -> info.getChild(at));
            if (child != null) look(child, seen);
        }
    }

    // ---- What went wrong ---------------------------------------------------------------------

    /** Why the allowed app is not there to be touched, or null: one word that a script can act on. */
    private String trouble() throws InterruptedException {
        if (!getContext().getSystemService(PowerManager.class).isInteractive()
                || getContext().getSystemService(KeyguardManager.class).isKeyguardLocked()) return "locked";
        if (exited()) return exit;
        if (hung) return "not responding";
        String front = front();
        if (hung) return "not responding";
        if (touched != null && !front.equals(touched)) {
            // the app is gone from the front: Android notes a crash a moment later
            for (int i = 0; i < 6; i++) {
                if (exited()) return exit;
                SystemClock.sleep(50);
            }
            touched = null;
        }
        if (ours(front)) return keyboardOverAll() ? "keyboard" : null;
        if (exit != null) return exit;
        return kind(front);
    }

    private String kind(String pack) {
        if (pack.endsWith("permissioncontroller") || pack.endsWith("packageinstaller")) return "permission";
        if (pack.equals("android") && shows("aerr_wait")) return "not responding";
        if (pack.equals("android") && shows("aerr_close")) return "crash";
        // no permission needed, unlike the state of the telephone; calls of other apps count too
        if (getContext().getSystemService(AudioManager.class).getMode() != AudioManager.MODE_NORMAL) return "call";
        return pack.equals("com.android.systemui") ? "notification" : "other app";
    }

    private boolean shows(String id) {
        AccessibilityNodeInfo root = active();
        return root != null && !root.findAccessibilityNodeInfosByViewId("android:id/" + id).isEmpty();
    }

    /** Whether an allowed app crashed or was closed for hanging since the last time this was asked. */
    private boolean exited() {
        if (Build.VERSION.SDK_INT < 30) return false;
        ui.adoptShellPermissionIdentity(android.Manifest.permission.DUMP);
        try {
            boolean found = false;
            Set<String> packs = new HashSet<>(allowed);
            packs.remove("*");
            if (touched != null) packs.add(touched);
            for (String pack : packs) {
                for (ApplicationExitInfo e : getContext().getSystemService(ActivityManager.class)
                        .getHistoricalProcessExitReasons(pack, 0, 3)) {
                    int why = e.getReason();
                    boolean anr = why == ApplicationExitInfo.REASON_ANR;
                    if (e.getTimestamp() <= lastExit || !anr && why != ApplicationExitInfo.REASON_CRASH
                            && why != ApplicationExitInfo.REASON_CRASH_NATIVE) continue;
                    lastExit = e.getTimestamp();
                    exit = anr ? "not responding" : "crash";
                    found = true;
                }
            }
            return found;
        } finally {
            ui.dropShellPermissionIdentity();
        }
    }

    // ---- Hand --------------------------------------------------------------------------------

    /** "also": a system screen the test opened itself, such as the file picker, named at the start and again for this one command. */
    private boolean mine(JSONObject c, String pack) {
        return ours(pack) || !pack.isEmpty() && also.contains(pack) && c.optString("also").equals(pack);
    }

    /**
     * "*" allows every app the owner of the phone may ask for. The system's own questions stay out of it, so that a permission,
     * an installation or a notification is never answered by accident: each has to be named with "also".
     */
    private boolean ours(String pack) {
        return allowed.contains(pack) || allowed.contains("*") && !pack.isEmpty() && !pack.equals("android")
                && !pack.equals("com.android.systemui") && !pack.endsWith("permissioncontroller") && !pack.endsWith("packageinstaller");
    }

    private String front() {
        AccessibilityNodeInfo root = active();
        String pack = root == null ? "" : string(root.getPackageName());
        if (ours(pack)) exit = null; // it is running again
        return pack;
    }

    private void stopped() throws Refused {
        if (human) throw new Refused("a person touched the phone: ask, then \"resume\"", "human");
        if (!brake) throw new Refused("the glass cannot be watched, a person could not stop this", "no brake");
    }

    private void mayWrite(JSONObject c, AccessibilityNodeInfo field) throws Exception {
        mayTouch(c);
        String pack = field == null ? "" : string(field.getPackageName());
        if (!mine(c, pack)) throw new Refused("the field belongs to: " + (pack.isEmpty() ? "nothing readable" : pack), "other app");
    }

    private void mayTouch(JSONObject c) throws Exception {
        stopped();
        String front = front();
        // between two windows, for example while the phone turns, there is none for a moment
        for (long start = SystemClock.uptimeMillis(); front.isEmpty() && !hung
                && SystemClock.uptimeMillis() - start < COVERED_MS; front = front()) awaitChange(50);
        if (allowed.contains("*") && getContext().getSystemService(AudioManager.class).getMode() == AudioManager.MODE_RINGTONE) {
            throw new Refused("the phone is ringing", "call");
        }
        if (!mine(c, front)) {
            String trouble = trouble();
            throw new Refused("in front: " + (front.isEmpty() ? "nothing readable" : front), trouble == null ? "changing" : trouble);
        }
    }

    /** The same for the window that lies on top at this very place: a notification or a call comes down over the app in front. */
    private void mayTouch(JSONObject c, float x, float y) throws Refused {
        mayTouch(c, x, y, false);
    }

    private void mayTouch(JSONObject c, float x, float y, boolean after) throws Refused {
        for (AccessibilityWindowInfo window : ui.getWindows()) {
            if (after && window.getType() == AccessibilityWindowInfo.TYPE_INPUT_METHOD) continue;
            if (!covers(window, (int) x, (int) y)) continue;
            AccessibilityNodeInfo root = answered(window::getRoot);
            String pack = root == null ? "" : string(root.getPackageName());
            if (mine(c, pack)) {
                if (!after) touched = pack;
                return;
            }
            Refused e = new Refused("at " + (int) x + "," + (int) y + ": " + (pack.isEmpty() ? "nothing readable" : pack),
                    hung ? "not responding" : window.getType() == AccessibilityWindowInfo.TYPE_INPUT_METHOD ? "keyboard" : kind(pack));
            e.passing = pack.isEmpty() && !hung;
            throw e;
        }
        Refused e = new Refused("nothing at " + (int) x + "," + (int) y, "off the screen");
        e.passing = true;
        throw e;
    }

    /**
     * Android tells of a new window up to a fifth of a second late, so a notification may have caught the finger unseen. If the
     * app reported no click and something now lies over the place, that is said instead of "ok".
     */
    private void arrived(JSONObject c, Node n, long before) throws Exception {
        for (long now; lastClick < before && (now = SystemClock.uptimeMillis()) < before + LATE_MS; ) awaitChange(before + LATE_MS - now);
        // another app in front means that the touch opened it; the answer names it as trouble anyway
        if (lastClick >= before || !ours(front())) return;
        try {
            mayTouch(c, n.box.exactCenterX(), n.box.exactCenterY(), true);
        } catch (Refused e) {
            if (e.passing || e.trouble.equals("not responding")) return;
            // a busy phone reports the click late
            for (long now, end = SystemClock.uptimeMillis() + PLACED_MS; lastClick < before
                    && (now = SystemClock.uptimeMillis()) < end; ) awaitChange(end - now);
            if (lastClick >= before) return;
            throw new Refused("something came over it during the touch and may have caught it: " + e.getMessage(), e.trouble);
        }
    }

    /** Whether the phone turned just now: for up to a third of a second Android then names places where nothing is. */
    private synchronized boolean turning() {
        long now = SystemClock.uptimeMillis();
        int r = rotation();
        if (r != rotation) {
            rotation = r;
            lastTurn = now;
        }
        return now - lastTurn < TURN_MS;
    }

    private int rotation() {
        return display().getRotation();
    }

    private Display display() {
        return getContext().getSystemService(DisplayManager.class).getDisplay(Display.DEFAULT_DISPLAY);
    }

    private static boolean covers(AccessibilityWindowInfo window, int x, int y) {
        if (Build.VERSION.SDK_INT >= 33) {
            Region region = new Region();
            window.getRegionInScreen(region);
            return region.contains(x, y);
        }
        Rect box = new Rect();
        window.getBoundsInScreen(box);
        return box.contains(x, y);
    }

    /** One finger. If something else came under it meanwhile, it is taken back (cancelled), which presses nothing. */
    private void gesture(JSONObject c, float x1, float y1, float x2, float y2, long ms) throws Refused {
        long down = SystemClock.uptimeMillis();
        touch(down, down, MotionEvent.ACTION_DOWN, x1, y1);
        for (long t; (t = SystemClock.uptimeMillis() - down) < ms && !human && brake; ) {
            float f = (float) t / ms;
            if (x1 != x2 || y1 != y2) touch(down, down + t, MotionEvent.ACTION_MOVE, x1 + (x2 - x1) * f, y1 + (y2 - y1) * f);
            SystemClock.sleep(Math.min(8, ms - t));
        }
        int end = MotionEvent.ACTION_CANCEL;
        try {
            stopped();
            if (turning()) {
                Refused e = new Refused("the phone turned", "changing");
                e.passing = true;
                throw e;
            }
            if ("tap".equals(c.optString("do")) && !c.has("x")) {
                // the list may have moved under the finger; and looking may take so long that it becomes a long press
                forget();
                Node n = find(c);
                if (n == null || !n.box.contains((int) x1, (int) y1) || SystemClock.uptimeMillis() - down > PRESS_MAX_MS) {
                    Refused e = new Refused("it moved away under the finger", "changing");
                    e.passing = true;
                    throw e;
                }
            }
            mayTouch(c, x1, y1, true); // a long press in a text field may bring up the keyboard
            end = MotionEvent.ACTION_UP;
        } finally {
            touch(down, SystemClock.uptimeMillis(), end, x2, y2);
        }
    }

    private void touch(long down, long time, int action, float x, float y) {
        MotionEvent e = MotionEvent.obtain(down, time, action, x, y, 0);
        e.setSource(InputDevice.SOURCE_TOUCHSCREEN);
        boolean taken = ui.injectInputEvent(e, true);
        e.recycle();
        if (!taken && action != MotionEvent.ACTION_CANCEL) throw new IllegalStateException("Android did not take the touch");
    }

    /** A picture of the screen, only while an allowed app is in front. What lies over it from other apps is painted black. */
    private byte[] shot(JSONObject c) throws Exception {
        mayTouch(c);
        List<Rect> others = others(c);
        Bitmap taken = ui.takeScreenshot();
        if (taken == null) throw new IllegalStateException("no picture (a protected screen?)");
        SystemClock.sleep(LATE_MS); // Android tells of a new window a little late
        others.addAll(others(c));
        mayTouch(c);
        Bitmap b = taken.copy(Bitmap.Config.ARGB_8888, true);
        Canvas canvas = new Canvas(b);
        Paint black = new Paint();
        for (Rect r : others) canvas.drawRect(r, black);
        int width = c.optInt("width", b.getWidth());
        Bitmap small = Bitmap.createScaledBitmap(b, width,
                b.getHeight() * width / b.getWidth(), true);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        small.compress(c.optBoolean("jpeg") ? Bitmap.CompressFormat.JPEG : Bitmap.CompressFormat.PNG, 85, out);
        return out.toByteArray();
    }

    /** Where windows of other apps are: beside the allowed one or over it. */
    private List<Rect> others(JSONObject c) {
        List<Rect> found = new ArrayList<>();
        Region free = new Region(-10_000, -10_000, 10_000, 10_000);
        for (AccessibilityWindowInfo window : ui.getWindows()) {
            Region region = new Region();
            if (Build.VERSION.SDK_INT >= 33) {
                window.getRegionInScreen(region);
            } else {
                Rect box = new Rect();
                window.getBoundsInScreen(box);
                region.set(box);
            }
            region.op(free, Region.Op.INTERSECT); // only what no window above it hides
            free.op(region, Region.Op.DIFFERENCE);
            AccessibilityNodeInfo root = answered(window::getRoot);
            if (root != null && mine(c, string(root.getPackageName()))) continue;
            android.graphics.RegionIterator parts = new android.graphics.RegionIterator(region);
            for (Rect r = new Rect(); parts.next(r); r = new Rect()) found.add(r);
        }
        return found;
    }
}
