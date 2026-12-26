package cn.lingxi.companion;

import android.content.Context;
import android.content.pm.PackageManager;

/** Read the installed APK metadata; never maintain a second release number. */
final class AppVersion {
    private AppVersion() {}
    static String name(Context context) {
        try {
            String version = context.getPackageManager()
                    .getPackageInfo(context.getPackageName(), 0).versionName;
            if (version == null || version.isEmpty())
                throw new IllegalStateException("Installed package has no versionName");
            return version;
        } catch (PackageManager.NameNotFoundException e) {
            throw new IllegalStateException("Installed package metadata unavailable", e);
        }
    }
}
