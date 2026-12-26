package cn.lingxi.companion;

import android.app.Instrumentation;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;
import android.os.Bundle;
import java.util.UUID;

/** Verifies first-time administrator setup and shared throttling in isolated preferences. */
public final class KioskSmokeTest extends Instrumentation {
    @Override public void onCreate(Bundle arguments) {
        super.onCreate(arguments);
        start();
    }

    @Override public void onStart() {
        Context target = getTargetContext();
        String prefix = "kiosk-test-" + UUID.randomUUID() + "-";
        Context isolated = new ContextWrapper(target) {
            @Override public Context getApplicationContext() { return this; }
            @Override public SharedPreferences getSharedPreferences(String name, int mode) {
                return target.getSharedPreferences(prefix + name, mode);
            }
        };
        Bundle result = new Bundle();
        int status = 1;
        try {
            KioskController controller = new KioskController(isolated);
            String fixture = UUID.randomUUID().toString();
            if (controller.hasPassword() || controller.setupPassword(fixture) != null
                    || controller.verify(fixture) != null) {
                throw new IllegalStateException("Administrator setup failed");
            }
            for (int i = 0; i < 5; i++) {
                if (controller.verify("invalid-fixture") == null) {
                    throw new IllegalStateException("Invalid password accepted");
                }
            }
            if (new KioskController(isolated).verify(fixture) == null) {
                throw new IllegalStateException("Cooldown was not shared across controllers");
            }
            result.putString("result", "Administrator setup, verification and shared cooldown passed.");
            status = 0;
        } catch (Exception error) {
            result.putString("error", error.getMessage());
        } finally {
            target.deleteSharedPreferences(prefix + "lingxi-admin");
            target.deleteSharedPreferences(prefix + KioskController.STATE);
        }
        finish(status, result);
    }
}
