package com.screenlocker.poc;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.util.Log;

import java.io.File;

import androidx.core.content.FileProvider;

/**
 * Launches the system package installer for a build staged by the OTA
 * update flow (see AdminWebServer /update*). The staged file lives in
 * app-private storage, so other apps (including the installer) can only
 * read it via a short-lived FileProvider grant, not a raw file:// path.
 */
public class UpdateInstaller {
    private static final String TAG = "UpdateInstaller";

    public static File stagedFile(Context context) {
        return new File(context.getFilesDir(), "staged_update.apk");
    }

    public static boolean launchInstall(Context context, File apk) {
        try {
            Uri uri = FileProvider.getUriForFile(context,
                    context.getPackageName() + ".fileprovider", apk);
            Intent intent = new Intent(Intent.ACTION_VIEW);
            intent.setDataAndType(uri, "application/vnd.android.package-archive");
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(intent);
            return true;
        } catch (Exception e) {
            Log.e(TAG, "Failed to launch installer", e);
            return false;
        }
    }
}
