package com.floatingtasktimer.app;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

public class TimerReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent intent) {
        String a = intent.getAction();
        if (Timer.ACTION_FINISH.equals(a)) {
            Timer.finish(c);
        } else if (Timer.ACTION_TOGGLE.equals(a)) {
            Timer.toggle(c);
        } else if (Timer.ACTION_RESET.equals(a) || Timer.ACTION_DISMISS.equals(a)) {
            Timer.reset(c);
        } else if (Timer.state(c) == Timer.RUNNING) { // after a reboot or app update
            Timer.schedule(c);
            Timer.refresh(c);
        }
    }
}
