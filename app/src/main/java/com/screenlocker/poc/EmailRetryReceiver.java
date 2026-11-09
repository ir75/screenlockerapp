package com.screenlocker.poc;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

/** Fired by EmailRetryScheduler to flush EmailSender's pending-email queue. */
public class EmailRetryReceiver extends BroadcastReceiver {
    private static final String TAG = "EmailRetryReceiver";

    @Override
    public void onReceive(Context context, Intent intent) {
        PendingResult result = goAsync();
        new Thread(() -> {
            try {
                boolean emptied = EmailSender.flushPending(context);
                Log.i(TAG, "Pending email retry: " + (emptied ? "queue emptied" : "items remain, rescheduling"));
                if (!emptied) {
                    EmailRetryScheduler.scheduleRetry(context);
                }
            } finally {
                result.finish();
            }
        }, "EmailRetry").start();
    }
}
