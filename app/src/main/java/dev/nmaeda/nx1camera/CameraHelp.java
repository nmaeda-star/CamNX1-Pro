package dev.nmaeda.nx1camera;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;
import android.provider.Settings;
import java.util.Scanner;

final class CameraHelp {
    private final Activity host;
    CameraHelp(Activity host) { this.host = host; }

    void guide(int page, Runnable finish) {
        String[] titles = {"Welcome to CamNX1 Pro", "Focus and shoot", "Keep an original"};
        String[] tips = {
                "Built for the NX1 rear camera. Allow camera access after this guide for live view and shooting. Photos are processed on this device.",
                "Hold the camera upright. Start in AE and tap your subject to focus. Press the white shutter and wait for the save message. Tap the thumbnail to review.",
                "Tap the recipe name to change the look. For editing later, turn on Save original YUV in Camera settings before shooting. Each original needs about 30 MB. Export originals before uninstalling."
        };
        AlertDialog.Builder dialog = new AlertDialog.Builder(host)
                .setTitle(titles[page]).setMessage((page + 1) + " / 3\n\n" + tips[page])
                .setOnCancelListener(d -> finish.run());
        if (page < 2) {
            dialog.setNegativeButton("Skip", (d, i) -> finish.run())
                    .setPositiveButton("Next", (d, i) -> guide(page + 1, finish));
        } else dialog.setPositiveButton("Done", (d, i) -> finish.run());
        if (page > 0) dialog.setNeutralButton("Back", (d, i) -> guide(page - 1, finish));
        dialog.show();
    }

    void show() {
        new AlertDialog.Builder(host).setTitle(host.getString(R.string.app_name) + "  " + BuildConfig.VERSION_NAME)
                .setItems(new String[]{"Quick start", "Exposure and recipes", "Camera access", "Privacy policy", "About", "MIT license"},
                        (d, i) -> {
                            switch (i) {
                                case 0 -> guide(0, () -> {});
                                case 1 -> info("Exposure and recipes",
                                        "AE adjusts shutter speed and ISO. Use EV to brighten or darken the photo. Tap AE to switch to manual. Select SS, ISO or WB and drag the dial. Double-tap to reset.\n\nTap the recipe name for a still preview. Apply changes future shots. Save JPEG makes a copy from an original. The live view does not simulate recipes.");
                                case 2 -> permission();
                                case 3, 5 -> {
                                    try (Scanner text = new Scanner(host.getResources().openRawResource(i == 3 ? R.raw.privacy : R.raw.license), "UTF-8")) {
                                        info(i == 3 ? "Privacy policy" : "MIT license", text.useDelimiter("\\A").next());
                                    }
                                }
                                case 4 -> info(host.getString(R.string.app_name), "Version " + BuildConfig.VERSION_NAME
                                        + " (" + BuildConfig.VERSION_CODE + ")\n\nIndependent beta for the NX1. No affiliation with the device manufacturer.\n\nPortrait capture • 3888 × 5184 JPEG\nOptional NV21 originals • Recipe format v1");
                            }
                        }).show();
    }

    void permission() {
        new AlertDialog.Builder(host).setTitle("Camera access")
                .setMessage("To use live view and take photos, open Permissions and allow Camera. Saved originals remain available without camera access.")
                .setNegativeButton("Close", null)
                .setPositiveButton("Settings", (d, i) -> {
                    try {
                        host.startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                Uri.parse("package:" + host.getPackageName())));
                    } catch (RuntimeException e) { info("Camera access", "Open Android Settings → Apps → CamNX1 Pro → Permissions."); }
                }).show();
    }

    void info(String title, String body) {
        new AlertDialog.Builder(host).setTitle(title).setMessage(body).setPositiveButton("Close", null).show();
    }
}
