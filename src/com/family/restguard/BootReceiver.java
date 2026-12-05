package com.family.restguard;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.util.Log;

/** 开机自启：装了以后重启盒子也能自动接管 */
public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context ctx, Intent intent) {
        try {
            if (intent == null) return;
            String action = intent.getAction();
            boolean boot = Intent.ACTION_BOOT_COMPLETED.equals(action)
                    || "android.intent.action.QUICKBOOT_POWERON".equals(action)
                    || "com.htc.intent.action.QUICKBOOT_POWERON".equals(action)
                    || "android.intent.action.REBOOT".equals(action);
            if (!boot) return;
            SharedPreferences prefs = ctx.getSharedPreferences("cfg", Context.MODE_PRIVATE);
            if (!prefs.getBoolean("autoboot", true)) return;
            ctx.startService(new Intent(ctx, QuizService.class));
            Log.i(QuizService.TAG, "boot: service started");
        } catch (Exception e) {
            Log.e(QuizService.TAG, "boot receiver: " + e);
        }
    }
}
