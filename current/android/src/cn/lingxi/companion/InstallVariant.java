package cn.lingxi.companion;

/** APK identity is independent of the Java/JNI namespace. */
final class InstallVariant {
    private static final String ORIGINAL = "cn.lingxi.companion";
    private InstallVariant() {}

    static boolean defaultKiosk(String packageName) {
        return ORIGINAL.equals(packageName);
    }
    static String maintenanceAction(String packageName) {
        return ORIGINAL.equals(packageName) ? "cn.lingxi.MAINTENANCE" : packageName+".MAINTENANCE";
    }
    static String usbAction(String packageName) {
        return packageName+".USB_PERMISSION";
    }
}
