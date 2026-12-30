package app.drift.player;

import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;

/** Start a Media3 scrub only after a finger clearly drags along the timeline. */
final class SeekGesture implements View.OnTouchListener {
    private final int slop;
    private float startX, startY;
    private boolean blocked, dragging;

    SeekGesture(View bar) {
        slop=ViewConfiguration.get(bar.getContext()).getScaledTouchSlop();
    }

    @Override public boolean onTouch(View bar, MotionEvent event) {
        int action=event.getActionMasked();
        if(action==MotionEvent.ACTION_DOWN) {
            startX=event.getX();
            startY=event.getY();
            blocked=false;
            dragging=false;
            return true;
        }
        if(blocked)return true;
        float dx=Math.abs(event.getX()-startX);
        float dy=Math.abs(event.getY()-startY);
        if(action==MotionEvent.ACTION_CANCEL||event.getPointerCount()!=1
                ||(dy>=slop&&dy>=dx)) {
            if(dragging) send(bar,event,MotionEvent.ACTION_CANCEL);
            blocked=true;
            dragging=false;
            return true;
        }

        if(!dragging) {
            // DefaultTimeBar jumps on DOWN. Defer that event, even for short taps.
            if(action!=MotionEvent.ACTION_MOVE||dx<slop||dx<dy*1.5f) return true;
            dragging=send(bar,event,MotionEvent.ACTION_DOWN);
            if(!dragging){ blocked=true; return true; }
        }
        if(action==MotionEvent.ACTION_UP) dragging=false;
        // Media3 receives the original movement and release, preserving its preview,
        // accessibility actions, keyboard controls and cancellation behavior.
        return false;
    }

    private boolean send(View bar,MotionEvent source,int action) {
        MotionEvent copy=MotionEvent.obtain(source);
        try {
            copy.setAction(action);
            if(action==MotionEvent.ACTION_DOWN)copy.setLocation(startX,startY);
            return bar.onTouchEvent(copy);
        } finally {
            copy.recycle();
        }
    }
}
