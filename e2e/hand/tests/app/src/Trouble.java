// Copyright (c) 2026 Belkis Aslani
// SPDX-License-Identifier: Apache-2.0
package io.github.beko2210.phonehand.trouble;

import android.Manifest;
import android.app.Activity;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Intent;
import android.net.LocalSocket;
import android.net.LocalSocketAddress;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

/** An app that misbehaves on request and counts every touch that reaches it. */
public class Trouble extends Activity {
    private static final long LOAD_MS = 1500;
    private static int top, touches;
    private TextView count;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        menu();
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent e) {
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
            touches++;
            count();
        }
        return super.dispatchTouchEvent(e);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        if (intent.getBooleanExtra("opened", false)) count.setText("the notification was opened");
        if (intent.hasExtra("socket")) new Thread(() -> stranger(intent.getStringExtra("socket"), intent.getStringExtra("token"))).start();
    }

    /** What another app on the phone could do even if it knew the socket's name and the token: speak to the helper. */
    private void stranger(String name, String token) {
        String answer;
        try (LocalSocket socket = new LocalSocket()) {
            socket.connect(new LocalSocketAddress(name));
            socket.setSoTimeout(3000);
            socket.getOutputStream().write((token + "\n{\"do\":\"top\"}\n").getBytes());
            answer = socket.getInputStream().read() < 0 ? "shut out" : "answered";
        } catch (java.net.SocketTimeoutException e) {
            answer = "let in, no answer";
        } catch (java.io.IOException e) {
            answer = "shut out";
        }
        String said = "stranger: " + answer;
        runOnUiThread(() -> count.setText(said));
    }

    private void count() {
        count.setText("top " + top + " of " + touches);
    }

    private void menu() {
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setFitsSystemWindows(true);
        // right under the status bar, where a notification comes down
        button(list, "Top", () -> { top++; count(); });
        count = new TextView(this);
        list.addView(count);
        count();
        button(list, "Load with a spinner", () -> load(new ProgressBar(this)));
        button(list, "Load late", () -> {
            SystemClock.sleep(300);
            load(new ProgressBar(this));
        });
        button(list, "Load with nothing", () -> load(new View(this)));
        button(list, "Load for ever", () -> setContentView(centered(new ProgressBar(this))));
        button(list, "Crash", () -> { throw new IllegalStateException("crash on request"); });
        button(list, "Hang", () -> SystemClock.sleep(20_000));
        button(list, "Ask", () -> requestPermissions(new String[] {Manifest.permission.CAMERA}, 1));
        button(list, "Notify", this::notifyLoudly);
        button(list, "Restless", this::restless);
        // a menu entry often opens a window with the same title; this app tells of no click for it
        Button rename = new Button(this);
        rename.setAllCaps(false);
        rename.setText("Rename");
        rename.setOnTouchListener((v, e) -> {
            if (e.getAction() == android.view.MotionEvent.ACTION_UP) new android.app.AlertDialog.Builder(this).setTitle("Rename").setMessage("Which name?").show();
            return true;
        });
        list.addView(rename);
        EditText field = new EditText(this);
        field.setHint("Write here");
        list.addView(field);
        // like a certain messenger: its hint is reported as if it were text
        EditText other = new EditText(this) {
            @Override
            public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(info);
                if (length() == 0) info.setText(getHint());
                info.setShowingHintText(false);
            }
        };
        other.setHint("Not here");
        list.addView(other);
        setContentView(list);
    }

    private void button(LinearLayout list, String text, Runnable action) {
        Button b = new Button(this);
        b.setAllCaps(false);
        b.setText(text);
        b.setOnClickListener(v -> action.run());
        list.addView(b);
    }

    private View centered(View v) {
        LinearLayout l = new LinearLayout(this);
        l.setGravity(Gravity.CENTER);
        l.addView(v, 200, 200);
        return l;
    }

    private void load(View meanwhile) {
        View page = centered(meanwhile);
        setContentView(page);
        page.postDelayed(() -> {
            TextView done = new TextView(this);
            done.setText("Loaded");
            done.setGravity(Gravity.CENTER);
            setContentView(done);
        }, LOAD_MS);
    }

    /** A list in which a new row slips in above the wanted one, again and again. */
    private void restless() {
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setFitsSystemWindows(true);
        TextView result = new TextView(this);
        list.addView(result);
        int[] hits = new int[2];
        Runnable show = () -> result.setText("wanted " + hits[0] + " wrong " + hits[1]);
        show.run();
        button(list, "Wanted", () -> { hits[0]++; show.run(); });
        for (int i = 0; i < 12; i++) button(list, "Other", () -> { hits[1]++; show.run(); });
        setContentView(list);
        list.postDelayed(new Runnable() {
            @Override
            public void run() {
                int at = list.indexOfChild(list.findViewWithTag("wanted"));
                View wanted = list.getChildAt(at);
                list.removeViewAt(at);
                list.addView(wanted, at % 9 + 1);
                list.postDelayed(this, 170);
            }
        }, 170);
        list.getChildAt(1).setTag("wanted");
    }

    private void notifyLoudly() {
        NotificationManager m = getSystemService(NotificationManager.class);
        m.createNotificationChannel(new NotificationChannel("loud", "Loud", NotificationManager.IMPORTANCE_HIGH));
        m.notify(1, new Notification.Builder(this, "loud").setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle("Something else").setContentText("comes down over the app")
                .setContentIntent(PendingIntent.getActivity(this, 0, new Intent(this, Trouble.class).putExtra("opened", true),
                        PendingIntent.FLAG_IMMUTABLE)).build());
    }
}
