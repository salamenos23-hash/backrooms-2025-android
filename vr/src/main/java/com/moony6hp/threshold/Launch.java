package com.moony6hp.threshold;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;

public class Launch extends Activity {
    static final String URL = "https://salamenos23-hash.github.io/backrooms-2025-android/";
    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        // 1) Wolvic: a real VR browser (not a flat window). Fully immersive.
        try {
            Intent w = new Intent(Intent.ACTION_VIEW, Uri.parse(URL));
            w.setComponent(new ComponentName("com.igalia.wolvic", "com.igalia.wolvic.VRBrowserActivity"));
            w.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(w);
            finish();
            return;
        } catch (Exception e) { }
        // 2) Fallback: whatever browser the headset has (Quest Browser).
        try {
            Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(URL));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } catch (Exception e) { }
        finish();
    }
}
