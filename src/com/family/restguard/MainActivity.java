package com.family.restguard;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

public class MainActivity extends Activity {

    private EditText edGrade, edSubject, edRequired, edUnlock, edDelay, edPin;
    private CheckBox cbAuto;
    private TextView tvStatus, tvMsg;
    private SharedPreferences prefs;

    private String hhmm(long ms) {
        return new java.text.SimpleDateFormat("HH:mm").format(new java.util.Date(ms));
    }

    private void say(String s) {
        tvMsg.setText(s);
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }

    // 直接问系统：这个包的服务到底在不在跑（比只看配置里的 running 标记可靠）
    private boolean serviceAlive() {
        android.app.ActivityManager am =
                (android.app.ActivityManager) getSystemService(ACTIVITY_SERVICE);
        java.util.List<android.app.ActivityManager.RunningServiceInfo> list = am.getRunningServices(64);
        for (android.app.ActivityManager.RunningServiceInfo info : list) {
            if (info.service.getPackageName().equals(getPackageName())) return true;
        }
        return false;
    }

    // 设完自动回桌面：家长少按一次返回，孩子也不用看设置页
    private void finishSoon(final long delayMs) {
        uiTick.postDelayed(new Runnable() {
            public void run() {
                moveTaskToBack(true);
                finish();
            }
        }, delayMs);
    }

    private final android.os.Handler uiTick = new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable ticker = new Runnable() {
        public void run() { refreshStatus(); uiTick.postDelayed(this, 1000); }
    };

    @Override
    protected void onResume() {
        super.onResume();
        uiTick.removeCallbacks(ticker);
        uiTick.post(ticker);
    }

    @Override
    protected void onPause() {
        super.onPause();
        uiTick.removeCallbacks(ticker);
    }

    // 状态从"系统里服务是否真在跑"来判断，界面不再骗人
    private void refreshStatus() {
        boolean alive = serviceAlive();
        long nextUp = prefs.getLong("nextPopUp", 0L);
        long overlayUp = prefs.getLong("overlayUp", 0L);
        long up = android.os.SystemClock.elapsedRealtime();
        long now = System.currentTimeMillis();
        if (!alive) {
            tvStatus.setText("状态：未运行（点「开始/保存」启动，或开机后会自动启动）");
            return;
        }
        if (overlayUp > 0 && up - overlayUp < 10 * 60 * 1000L) {
            tvStatus.setText("状态：正在答题（孩子按 1/2/3 作答）");
            return;
        }
        if (nextUp > 0) {
            long left = Math.max(0L, nextUp - up);
            tvStatus.setText("状态：运行中 · 下次自动弹 " + hhmm(now + left)
                    + "（还有 " + (left / 60000) + " 分 " + ((left / 1000) % 60) + " 秒）");
            return;
        }
        tvStatus.setText("状态：运行中");
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = getSharedPreferences("cfg", MODE_PRIVATE);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.rgb(12, 16, 28));
        root.setPadding(48, 16, 48, 16);

        TextView title = new TextView(this);
        title.setText("休息提醒 · 答题解锁");
        title.setTextColor(Color.WHITE);
        title.setTextSize(21);
        title.setGravity(Gravity.CENTER_HORIZONTAL);
        root.addView(title, lp(0, 44));

        tvStatus = new TextView(this);
        tvStatus.setTextColor(Color.rgb(120, 200, 140));
        tvStatus.setTextSize(14);
        tvStatus.setText("状态：未运行");
        root.addView(tvStatus, lp(0, 28));

        TextView tvHint = new TextView(this);
        tvHint.setTextColor(Color.rgb(140, 150, 165));
        tvHint.setTextSize(12);
        tvHint.setText("提示：开机后会自动计时，进这个界面不用动；改完参数点「开始/保存」——已在计时时只保存参数，不会重新计时。");
        root.addView(tvHint, lp(0, 0));

        edGrade = addRow(root, "年级 (1/2/3)", String.valueOf(prefs.getInt("grade", 2)));
        edSubject = addRow(root, "科目 0数学1语文2英语3混", String.valueOf(prefs.getInt("subject", 0)));
        edRequired = addRow(root, "连对几道", String.valueOf(prefs.getInt("required", 3)));
        edUnlock = addRow(root, "答对给几分钟", String.valueOf(prefs.getInt("unlockMin", 5)));
        edDelay = addRow(root, "隔几分钟弹一次", String.valueOf(prefs.getInt("delayMin", 15)));
        edPin = addRow(root, "关闭密码", prefs.getString("pin", "1234"));

        cbAuto = new CheckBox(this);
        cbAuto.setText("开机自动开始");
        cbAuto.setTextColor(Color.rgb(180, 190, 205));
        cbAuto.setTextSize(14);
        cbAuto.setChecked(prefs.getBoolean("autoboot", true));
        root.addView(cbAuto, lp(0, 0));

        LinearLayout btns = new LinearLayout(this);
        btns.setOrientation(LinearLayout.HORIZONTAL);

        Button btnStart = makeButton(btns, "开始/保存");
        btnStart.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                save();
                long nextUp = prefs.getLong("nextPopUp", 0L);
                if (serviceAlive() && nextUp > android.os.SystemClock.elapsedRealtime()) {
                    // 已经在计时：只保存参数，绝不重新计时（孩子不会因此"多耗一段"）
                    say("已保存 · 计时未重置，还是 " + hhmm(System.currentTimeMillis() + (nextUp - android.os.SystemClock.elapsedRealtime())) + " 弹，返回桌面");
                } else {
                    startService(false);
                    say("已开始计时，" + prefs.getInt("delayMin", 15) + " 分钟后自动弹，返回桌面");
                }
                refreshStatus();
                finishSoon(2200);
            }
        });

        Button btnPop = makeButton(btns, "马上弹一次");
        btnPop.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                save();
                startService(true);
                say("已立即弹出，孩子按 1/2/3 作答");
                finishSoon(600);
            }
        });

        Button btnStop = makeButton(btns, "停止(要密码)");
        btnStop.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { askPinAndStop(); }
        });
        root.addView(btns, lp(0, 52));

        tvMsg = new TextView(this);
        tvMsg.setTextColor(Color.rgb(240, 200, 120));
        tvMsg.setTextSize(12);
        tvMsg.setText("");
        root.addView(tvMsg, lp(0, 0));

        ScrollView sv = new ScrollView(this);
        sv.setFillViewport(true);
        sv.addView(root, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        setContentView(sv);
        getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
    }

    private LinearLayout.LayoutParams lp(int w, int h) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                w == 0 ? ViewGroup.LayoutParams.MATCH_PARENT : w,
                h == 0 ? ViewGroup.LayoutParams.WRAP_CONTENT : h);
        p.topMargin = 8;
        return p;
    }

    private EditText addRow(LinearLayout parent, String label, String value) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);

        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setTextColor(Color.rgb(180, 190, 205));
        tv.setTextSize(14);
        row.addView(tv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.0f));

        EditText ed = new EditText(this);
        ed.setInputType(InputType.TYPE_CLASS_NUMBER);
        ed.setText(value);
        ed.setTextColor(Color.WHITE);
        ed.setTextSize(16);
        ed.setBackgroundColor(Color.rgb(30, 38, 56));
        row.addView(ed, new LinearLayout.LayoutParams(190, 44));

        parent.addView(row, lp(0, 0));
        return ed;
    }

    private Button makeButton(LinearLayout parent, String text) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextSize(15);
        b.setFocusable(true);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, 50, 1.0f);
        p.leftMargin = 6;
        p.rightMargin = 6;
        parent.addView(b, p);
        return b;
    }

    private int readInt(EditText ed, int def) {
        try { return Integer.parseInt(ed.getText().toString().trim()); }
        catch (Exception e) { return def; }
    }

    private void save() {
        SharedPreferences.Editor e = prefs.edit();
        e.putInt("grade", clamp(readInt(edGrade, 2), 1, 3));
        e.putInt("subject", clamp(readInt(edSubject, 0), 0, 3));
        e.putInt("required", clamp(readInt(edRequired, 3), 1, 10));
        e.putInt("unlockMin", clamp(readInt(edUnlock, 5), 1, 60));
        e.putInt("delayMin", clamp(readInt(edDelay, 15), 1, 600));
        String pin = edPin.getText().toString().trim();
        e.putString("pin", pin.length() == 0 ? "1234" : pin);
        e.putBoolean("autoboot", cbAuto.isChecked());
        e.commit();
    }

    private void startService(boolean popNow) {
        save();
        Intent i = new Intent(this, QuizService.class);
        if (popNow) i.putExtra("cmd", "pop");
        startService(i);
        refreshStatus();
    }

    private void askPinAndStop() {
        final EditText input = new EditText(this);
        input.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        input.setTextColor(Color.BLACK);
        new AlertDialog.Builder(this)
                .setTitle("输入关闭密码")
                .setView(input)
                .setPositiveButton("确定", new DialogInterface.OnClickListener() {
                    public void onClick(DialogInterface d, int w) {
                        String want = prefs.getString("pin", "1234");
                        if (want.equals(input.getText().toString().trim())) {
                            stopService(new Intent(MainActivity.this, QuizService.class));
                            prefs.edit().putBoolean("running", false).putLong("nextPopUp", 0L)
                                    .putLong("overlayUp", 0L).commit();
                            say("已停止，不会再弹。要恢复请点「开始/保存」");
                        } else {
                            say("密码不对，没有停止");
                        }
                        refreshStatus();
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private int clamp(int v, int lo, int hi) {
        if (v < lo) return lo;
        if (v > hi) return hi;
        return v;
    }
}
