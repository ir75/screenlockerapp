package com.screenlocker.poc;

import android.content.Context;

/**
 * Converts dp to pixels using the current display's density (P2 #17).
 * OverlayService/AdminActivity used raw pixel literals (setWidth(600),
 * padding 32, etc.) picked by eyeballing one physical tablet — correct only
 * on that exact density, visibly wrong (too small/too large) on any other.
 */
final class DisplayUtil {
    private DisplayUtil() {
    }

    static int dp(Context context, int dpValue) {
        return Math.round(dpValue * context.getResources().getDisplayMetrics().density);
    }
}
