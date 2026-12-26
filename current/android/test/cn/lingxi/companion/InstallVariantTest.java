package cn.lingxi.companion;

public final class InstallVariantTest {
    public static void main(String[] args) {
        String original="cn.lingxi.companion", next=original+".next";
        assert InstallVariant.defaultKiosk(original);
        assert !InstallVariant.defaultKiosk(next);
        assert !InstallVariant.defaultKiosk("other");
        assert "cn.lingxi.MAINTENANCE".equals(InstallVariant.maintenanceAction(original));
        assert (next+".MAINTENANCE").equals(InstallVariant.maintenanceAction(next));
        assert (original+".USB_PERMISSION").equals(InstallVariant.usbAction(original));
        assert (next+".USB_PERMISSION").equals(InstallVariant.usbAction(next));
        System.out.println("PASS Separate kiosk defaults, maintenance and USB broadcasts");
    }
}
