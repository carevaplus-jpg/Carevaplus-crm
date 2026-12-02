package com.carevaplus.jarvis.voice;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * After a restart Android does not let an app open the microphone until the user opens it, so when
 * "Hey Jarvis" is switched on this only posts "Tap to start listening for 'Hey Jarvis'".
 */
public final class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent intent) {
        if (!Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())) return;
        if (ListenService.enabled(c)) ListenService.postTapToStart(c);
    }
}
