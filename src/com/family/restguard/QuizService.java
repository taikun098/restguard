package com.family.restguard;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.TextView;
import java.util.Random;

public class QuizService extends Service {

    public static final String TAG = "RestGuard";
    public static final String ACTION_ALARM = "com.family.restguard.ALARM";
    private static final int NOTI_ID = 1001;
    private static final int ALARM_REQ = 1;

    private WindowManager wm;
    private OverlayView overlay;
    private SharedPreferences prefs;
    private Handler handler = new Handler(Looper.getMainLooper());
    private boolean showing = false;

    // 配置
    private int grade = 2;
    private int subject = 0;   // 0=数学 1=语文 2=英语 3=混合
    private int required = 3;
    private int unlockMin = 5;
    private int firstDelayMin = 15;

    private Question question;
    private int streak = 0;

    @Override
    public void onCreate() {
        super.onCreate();
        wm = (WindowManager) getSystemService(Context.WINDOW_SERVICE);
        prefs = getSharedPreferences("cfg", MODE_PRIVATE);
        overlay = new OverlayView(this);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        ensureForeground();
        loadConfig();
        if (intent != null && ACTION_ALARM.equals(intent.getAction())) {
            Log.i(TAG, "alarm fired");
            popNow();
            return START_STICKY;
        }
        if (intent != null && "pop".equals(intent.getStringExtra("cmd"))) {
            // 允许命令行临时指定科目/年级（方便批量配置与自动化测试）
            int sj = intent.getIntExtra("subject", -1);
            if (sj >= 0 && sj <= 3) prefs.edit().putInt("subject", sj).commit();
            int gr = intent.getIntExtra("grade", -1);
            if (gr >= 1 && gr <= 3) prefs.edit().putInt("grade", gr).commit();
            popNow();
            return START_STICKY;
        }
        // 启动/系统重启拉活：按当前间隔重新排一次，不弹
        schedule(firstDelayMin * 60L);
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        hideOverlay();
        cancelAlarm();
        handler.removeCallbacksAndMessages(null);
        prefs.edit().putBoolean("running", false).putLong("nextPopUp", 0L).putLong("overlayUp", 0L).commit();
        try { stopForeground(true); } catch (Throwable t) { }
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) { return null; }

    // ---- 前台服务：提高存活率，被杀后系统更容易拉回 ----
    private void ensureForeground() {
        try {
            Notification.Builder b = new Notification.Builder(this)
                    .setSmallIcon(android.R.drawable.ic_dialog_info)
                    .setContentTitle("休息提醒")
                    .setContentText("计时中，到点会自动弹出答题")
                    .setOngoing(true);
            startForeground(NOTI_ID, b.build());
        } catch (Throwable t) {
            Log.e(TAG, "startForeground: " + t);
        }
    }

    private PendingIntent alarmPi() {
        Intent i = new Intent(this, QuizService.class);
        i.setAction(ACTION_ALARM);
        return PendingIntent.getService(this, ALARM_REQ, i, PendingIntent.FLAG_UPDATE_CURRENT);
    }

    private void setAlarm(long triggerElapsed) {
        try {
            AlarmManager am = (AlarmManager) getSystemService(Context.ALARM_SERVICE);
            am.set(AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerElapsed, alarmPi());
            long left = (triggerElapsed - SystemClock.elapsedRealtime()) / 1000;
            Log.i(TAG, "alarm set, fire in " + left + "s");
        } catch (Throwable t) {
            Log.e(TAG, "setAlarm: " + t);
        }
    }

    private void cancelAlarm() {
        try {
            AlarmManager am = (AlarmManager) getSystemService(Context.ALARM_SERVICE);
            am.cancel(alarmPi());
        } catch (Throwable t) {
            Log.e(TAG, "cancelAlarm: " + t);
        }
    }

    private void loadConfig() {
        grade = prefs.getInt("grade", 2);
        subject = prefs.getInt("subject", 0);
        if (subject < 0 || subject > 3) subject = 0;
        required = prefs.getInt("required", 3);
        unlockMin = prefs.getInt("unlockMin", 5);
        firstDelayMin = prefs.getInt("delayMin", 5);
        if (grade < 1 || grade > 3) grade = 2;
        if (required < 1) required = 3;
        if (unlockMin < 1) unlockMin = 5;
        if (firstDelayMin < 1) firstDelayMin = 5;
    }

    private void schedule(long seconds) {
        handler.removeCallbacksAndMessages(null);
        long at = SystemClock.elapsedRealtime() + seconds * 1000L;
        // 把真实状态写进配置，界面回来能看到"运行中 / 下次几点弹"
        prefs.edit()
                .putBoolean("running", true)
                .putLong("nextPopUp", at)
                .putLong("overlayUp", 0L)
                .commit();
        handler.postDelayed(popRunnable, seconds * 1000L);
        setAlarm(at);   // 双保险：进程被杀也由系统闹钟唤醒
        ensureForeground();
    }

    private final Runnable popRunnable = new Runnable() {
        @Override
        public void run() { popNow(); }
    };

    private boolean paused = false;

    public void setPaused(boolean p) {
        paused = p;
        if (p) {
            handler.removeCallbacksAndMessages(null);
            cancelAlarm();
            hideOverlay();
        } else {
            loadConfig();
            schedule(firstDelayMin * 60L);
        }
    }

    private void popNow() {
        if (paused) return;
        cancelAlarm();
        handler.removeCallbacksAndMessages(null);
        loadConfig();
        if (firstDelayMin < 1) firstDelayMin = 5;
        if (showing) {
            Log.i(TAG, "pop skipped, overlay already shown");
            return;
        }
        streak = 0;
        question = newQuestion(grade);
        prefs.edit()
                .putBoolean("running", true)
                .putLong("overlayUp", android.os.SystemClock.elapsedRealtime())
                .putLong("nextPopUp", 0L)
                .putLong("lastPopAt", System.currentTimeMillis())
                .commit();
        Log.i(TAG, "QUIZ " + question.text + " | ans=" + question.answerText() + " | idx=" + question.correctIndex
                + " | opts=" + question.options[0] + "," + question.options[1] + "," + question.options[2]);
        showOverlay();
    }

    private void showOverlay() {
        if (showing) { overlay.invalidate(); return; }
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_SYSTEM_ALERT,
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                android.graphics.PixelFormat.TRANSLUCENT);
        lp.packageName = getPackageName();
        try {
            wm.addView(overlay, lp);
            showing = true;
            overlay.requestFocus();
            Log.i(TAG, "overlay shown");
        } catch (Exception e) {
            Log.e(TAG, "addView failed: " + e);
        }
    }

    private void hideOverlay() {
        if (!showing) return;
        try {
            wm.removeView(overlay);
        } catch (Exception e) {
            Log.e(TAG, "removeView: " + e);
        }
        showing = false;
    }

    private void onCorrect() {
        streak++;
        Log.i(TAG, "correct, streak=" + streak);
        if (streak >= required) {
            Log.i(TAG, "unlocked, next in " + unlockMin + " min");
            hideOverlay();
            streak = 0;
            schedule(unlockMin * 60L);
        } else {
            question = newQuestion(grade);
            Log.i(TAG, "NEXT " + question.text + " | ans=" + question.answerText() + " | idx=" + question.correctIndex
                    + " | opts=" + question.options[0] + "," + question.options[1] + "," + question.options[2]);
            overlay.invalidate();
        }
    }

    private void onWrong() {
        streak = 0;
        Log.i(TAG, "wrong, streak reset");
        question = newQuestion(grade);
        Log.i(TAG, "NEXT " + question.text + " | ans=" + question.answerText() + " | idx=" + question.correctIndex
                + " | opts=" + question.options[0] + "," + question.options[1] + "," + question.options[2]);
        overlay.invalidate();
    }

    // ---------------- 题库 ----------------

    static class Question {
        String text;
        String[] options = new String[3];
        int correctIndex;

        String answerText() { return options[correctIndex]; }
    }

    private final Random rnd = new Random();

    // 语文（二年级）：{题干, 正确, 干扰1, 干扰2}
    private static final String[][] CN = {
        {"“大”的反义词是", "小", "多", "高"},
        {"“开”的反义词是", "关", "推", "拉"},
        {"“快”的反义词是", "慢", "急", "远"},
        {"“前”的反义词是", "后", "进", "里"},
        {"“冷”的反义词是", "热", "暖", "凉"},
        {"“黑”的反义词是", "白", "灰", "暗"},
        {"“高兴”的反义词是", "难过", "开心", "快乐"},
        {"一（  ）铅笔", "支", "只", "条"},
        {"一（  ）白云", "朵", "片", "块"},
        {"一（  ）马", "匹", "头", "只"},
        {"一（  ）鱼", "条", "只", "匹"},
        {"一（  ）书", "本", "张", "片"},
        {"一（  ）纸", "张", "本", "块"},
        {"一（  ）葡萄", "串", "个", "只"},
        {"三心二（  ）", "意", "义", "易"},
        {"一心一（  ）", "意", "义", "亿"},
        {"五颜六（  ）", "色", "彩", "光"},
        {"画蛇添（  ）", "足", "脚", "腿"},
        {"守株待（  ）", "兔", "虎", "鹿"},
        {"“床前明月光”下一句是", "疑是地上霜", "举头望明月", "低头思故乡"},
        {"“春眠不觉晓”下一句是", "处处闻啼鸟", "夜来风雨声", "花落知多少"},
        {"“锄禾日当午”下一句是", "汗滴禾下土", "粒粒皆辛苦", "谁知盘中餐"},
        {"“白日依山尽”下一句是", "黄河入海流", "欲穷千里目", "更上一层楼"},
        {"“两个黄鹂鸣翠柳”下一句是", "一行白鹭上青天", "窗含西岭千秋雪", "门泊东吴万里船"},
        {"“一年之计在于（  ）”", "春", "夏", "秋"},
        {"拼音 bái 对应哪个字", "白", "百", "伯"},
        {"拼音 shū 对应哪个字", "书", "输", "叔"},
        {"拼音 yǔ 对应哪个字", "雨", "语", "鱼"},
        {"拼音 mǎ 对应哪个字", "马", "码", "蚂"},
        {"“河”的部首是", "氵", "可", "口"},
        {"“花”的部首是", "艹", "化", "亻"},
        {"“明”的部首是", "日", "月", "目"},
        {"“妈”的部首是", "女", "马", "母"},
        {"我（  ）家里", "在", "再", "仔"},
        {"（  ）见", "再", "在", "载"},
        {"高兴（  ）跳起来", "地", "的", "得"},
        {"（  ）的阳光", "温暖", "热闹", "吵闹"},
        {"（  ）的春天", "美丽", "吵闹", "甜"},
        {"“晴”的反义词是", "阴", "朗", "光"},
        {"“山”的量词是 一（  ）山", "座", "条", "只"}
    };

    // 英语（二年级）：{题干, 正确, 干扰1, 干扰2}
    private static final String[][] EN = {
        {"apple 是什么意思", "苹果", "香蕉", "橘子"},
        {"banana 是什么意思", "香蕉", "苹果", "西瓜"},
        {"cat 是什么意思", "猫", "狗", "鸟"},
        {"dog 是什么意思", "狗", "猫", "猪"},
        {"book 是什么意思", "书", "笔", "包"},
        {"pen 是什么意思", "钢笔", "书", "尺子"},
        {"red 是什么意思", "红色", "蓝色", "绿色"},
        {"blue 是什么意思", "蓝色", "红色", "黄色"},
        {"big 是什么意思", "大的", "小的", "高的"},
        {"small 是什么意思", "小的", "大的", "长的"},
        {"happy 是什么意思", "高兴的", "伤心的", "累的"},
        {"water 是什么意思", "水", "火", "风"},
        {"milk 是什么意思", "牛奶", "面包", "鸡蛋"},
        {"school 是什么意思", "学校", "医院", "商店"},
        {"teacher 是什么意思", "老师", "学生", "医生"},
        {"mother 是什么意思", "妈妈", "爸爸", "哥哥"},
        {"father 是什么意思", "爸爸", "妈妈", "姐姐"},
        {"one 是什么意思", "一", "二", "三"},
        {"three 是什么意思", "三", "二", "四"},
        {"苹果 用英语怎么说", "apple", "banana", "orange"},
        {"猫 用英语怎么说", "cat", "dog", "pig"},
        {"书 用英语怎么说", "book", "pen", "bag"},
        {"红色 用英语怎么说", "red", "blue", "green"},
        {"三 用英语怎么说", "three", "two", "four"},
        {"老师 用英语怎么说", "teacher", "student", "doctor"},
        {"妈妈 用英语怎么说", "mother", "father", "sister"},
        {"你好 用英语怎么说", "Hello", "Bye", "Sorry"},
        {"谢谢 用英语怎么说", "Thank you", "Sorry", "Please"},
        {"字母 A 后面是", "B", "C", "D"},
        {"字母 Z 前面是", "Y", "X", "W"},
        {"字母 E 后面是", "F", "G", "D"},
        {"星期一 用英语怎么说", "Monday", "Sunday", "Tuesday"}
    };

    private Question newQuestion(int g) {
        int s = subject;
        if (s == 3) s = rnd.nextInt(3);          // 混合：数学/语文/英语各三分之一
        if (s == 1) return fromBank(CN);
        if (s == 2) return fromBank(EN);
        return mathQuestion(g);
    }

    private Question fromBank(String[][] bank) {
        String[] e = bank[rnd.nextInt(bank.length)];
        Question q = new Question();
        q.text = e[0];
        q.options[0] = e[1];
        q.options[1] = e[2];
        q.options[2] = e[3];
        for (int i = 2; i > 0; i--) {
            int j = rnd.nextInt(i + 1);
            String t = q.options[i]; q.options[i] = q.options[j]; q.options[j] = t;
        }
        for (int i = 0; i < 3; i++) if (e[1].equals(q.options[i])) q.correctIndex = i;
        return q;
    }

    private int r(int min, int max) {
        return min + rnd.nextInt(max - min + 1);
    }

    private Question mathQuestion(int g) {
        Question q = new Question();
        int a, b, c, ans;
        if (g == 1) {
            if (rnd.nextInt(2) == 0) {
                a = r(2, 15); b = r(2, 20 - a - 1);
                if (b < 1) b = 1;
                ans = a + b;
                q.text = a + " + " + b + " = ?";
            } else {
                a = r(6, 20); b = r(1, a - 1);
                ans = a - b;
                q.text = a + " - " + b + " = ?";
            }
        } else if (g == 2) {
            int kind = rnd.nextInt(4);
            if (kind == 0) {
                a = r(10, 85); b = r(10, 100 - a);
                ans = a + b;
                q.text = a + " + " + b + " = ?";
            } else if (kind == 1) {
                a = r(30, 99); b = r(10, a - 1);
                ans = a - b;
                q.text = a + " - " + b + " = ?";
            } else if (kind == 2) {
                a = r(2, 9); b = r(2, 9);
                ans = a * b;
                q.text = a + " × " + b + " = ?";
            } else {
                b = r(2, 9); c = r(2, 9);
                ans = c;
                q.text = (b * c) + " ÷ " + b + " = ?";
            }
        } else {
            int kind = rnd.nextInt(3);
            if (kind == 0) {
                a = r(2, 9); b = r(2, 9); c = r(1, 30);
                ans = a * b + c;
                q.text = a + " × " + b + " + " + c + " = ?";
            } else if (kind == 1) {
                a = r(2, 9); b = r(2, 9); c = r(2, 8);
                ans = (a + b) * c;
                q.text = "(" + a + " + " + b + ") × " + c + " = ?";
            } else {
                a = r(20, 90); b = r(2, 9); c = r(2, 9);
                ans = a + b * c;
                q.text = a + " + " + b + " × " + c + " = ?";
            }
        }
        // 干扰项：答案附近不等且非负
        int[] offs = {1, -1, 2, -2, 3, -3, 10, -10, 5, -5};
        int[] vals = new int[3];
        int got = 0;
        while (got < 2) {
            int d = offs[rnd.nextInt(offs.length)];
            int v = ans + d;
            if (v < 0) continue;
            boolean dup = false;
            for (int i = 0; i < got; i++) if (vals[i] == v) dup = true;
            if (v == ans || dup) continue;
            vals[got] = v;
            got++;
        }
        vals[2] = ans;
        // 打乱
        for (int i = 2; i > 0; i--) {
            int j = rnd.nextInt(i + 1);
            int t = vals[i]; vals[i] = vals[j]; vals[j] = t;
        }
        for (int i = 0; i < 3; i++) {
            q.options[i] = String.valueOf(vals[i]);
            if (vals[i] == ans) q.correctIndex = i;
        }
        return q;
    }

    // ---------------- 覆盖层 ----------------

    private class OverlayView extends View {

        private Paint pTitle, pQuiz, pOpt, pFoot, pMark;
        private Paint fill;

        public OverlayView(Context ctx) {
            super(ctx);
            setWillNotDraw(false);
            setFocusable(true);
            setFocusableInTouchMode(true);
            setBackgroundColor(Color.rgb(8, 12, 22));

            Typeface tf = Typeface.create("sans-serif", Typeface.NORMAL);
            pTitle = new Paint();
            pTitle.setAntiAlias(true);
            pTitle.setTypeface(tf);
            pTitle.setTextSize(30 * scale());
            pTitle.setColor(Color.rgb(150, 180, 220));

            pQuiz = new Paint();
            pQuiz.setAntiAlias(true);
            pQuiz.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
            pQuiz.setTextSize(84 * scale());
            pQuiz.setColor(Color.WHITE);

            pOpt = new Paint();
            pOpt.setAntiAlias(true);
            pOpt.setTypeface(tf);
            pOpt.setTextSize(40 * scale());
            pOpt.setColor(Color.WHITE);

            pMark = new Paint();
            pMark.setAntiAlias(true);
            pMark.setTypeface(tf);
            pMark.setTextSize(38 * scale());
            pMark.setColor(Color.rgb(150, 180, 220));

            pFoot = new Paint();
            pFoot.setAntiAlias(true);
            pFoot.setTypeface(tf);
            pFoot.setTextSize(22 * scale());
            pFoot.setColor(Color.rgb(120, 130, 145));

            fill = new Paint();
            fill.setAntiAlias(true);
        }

        private float scale() {
            float w = getResources().getDisplayMetrics().widthPixels;
            return w / 1280f;
        }

        private void center(String s, Paint p, float y) {
            float w = p.measureText(s);
            canvasRef.drawText(s, (getWidth() - w) / 2f, y, p);
        }

        private Canvas canvasRef;

        @Override
        protected void onDraw(Canvas c) {
            canvasRef = c;
            int W = getWidth(), H = getHeight();
            Log.i(TAG, "onDraw w=" + W + " h=" + H);
            c.drawColor(Color.rgb(8, 12, 22));
            if (W == 0 || H == 0) return;
            float s = scale();

            String[] marks = {"①", "②", "③"};
            String[] keys = {"1", "2", "3"};
            String qt = question == null ? "" : question.text;

            center("休息时间到了 · 答对 " + required + " 道才能继续看", pTitle, 128 * s);
            center(qt, pQuiz, 280 * s);

            for (int i = 0; i < 3; i++) {
                float y = (400 + i * 82) * s;
                float left = W * 0.22f;
                float hintX = W * 0.74f;
                String mark = marks[i];
                String val = question == null ? "" : question.options[i];
                String hint = "按【" + keys[i] + "】";
                c.drawText(mark, left, y, pMark);
                c.drawText(val, left + 70 * s, y, pOpt);
                c.drawText(hint, hintX, y, pMark);
            }

            int idx = Math.min(streak + 1, required);
            center("第 " + idx + " 题 / 共 " + required + " 题 · 答错换新题", pFoot, H - 46 * s);
        }

        @Override
        public boolean onKeyDown(int keyCode, KeyEvent event) {
            int pick = -1;
            if (keyCode >= KeyEvent.KEYCODE_1 && keyCode <= KeyEvent.KEYCODE_3) {
                pick = keyCode - KeyEvent.KEYCODE_1;
            } else if (keyCode >= KeyEvent.KEYCODE_NUMPAD_1 && keyCode <= KeyEvent.KEYCODE_NUMPAD_3) {
                pick = keyCode - KeyEvent.KEYCODE_NUMPAD_1;
            }
            if (pick >= 0 && question != null) {
                if (pick == question.correctIndex) onCorrect();
                else onWrong();
                return true;
            }
            // 其它键（返回/方向/确定）一律吞掉，防止误操作
            return true;
        }
    }
}
