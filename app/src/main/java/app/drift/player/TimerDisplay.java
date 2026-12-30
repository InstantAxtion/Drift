package app.drift.player;

import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;

/** Refresh a visible screen at the timer's second boundaries, including after resume. */
final class TimerDisplay implements Runnable, SharedPreferences.OnSharedPreferenceChangeListener {
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final IntervalTimer timer;
    private final Runnable render;
    private boolean visible;

    TimerDisplay(IntervalTimer timer, Runnable render) {
        this.timer = timer;
        this.render = render;
    }

    void start() {
        if(visible)return;
        visible = true;
        timer.observe(this);
        run();
    }

    void stop() {
        if(!visible)return;
        visible = false;
        timer.unobserve(this);
        handler.removeCallbacks(this);
    }

    @Override public void onSharedPreferenceChanged(SharedPreferences prefs, String key) {
        run();
    }

    @Override public void run() {
        if (!visible) return;
        handler.removeCallbacks(this);
        long left = timer.remaining();
        if (timer.running() && left > 0) {
            handler.postDelayed(this, 1 + (left - 1) % 1000);
        }
        render.run();
    }
}
