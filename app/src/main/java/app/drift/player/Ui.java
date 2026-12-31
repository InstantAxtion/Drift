package app.drift.player;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.*;
import android.graphics.drawable.*;
import android.view.*;
import android.widget.*;
import androidx.core.graphics.PathParser;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

final class Ui {
    // Common to both editions. The wave and highlight come from the launcher artwork.
    static final int BG=0xff081a31, PANEL=0xff102d50, WAVE=0xff133566, ACCENT=0xff69d1fe,
            INK=0xff071e38, WHITE=Color.WHITE, MUTED=0xffb1c9e2, LINE=0xff305479;
    static final int MATCH=-1, WRAP=-2;
    final Activity a;
    Ui(Activity activity) { a=activity; }
    int d(float v) { return Math.round(a.getResources().getDisplayMetrics().density*v); }
    LinearLayout box(int orientation) {
        LinearLayout v=new LinearLayout(a);
        v.setOrientation(orientation);
        v.setGravity(Gravity.CENTER_VERTICAL);
        return v;
    }
    LinearLayout row() { return box(LinearLayout.HORIZONTAL); }
    LinearLayout column() { return box(LinearLayout.VERTICAL); }
    LinearLayout.LayoutParams lp(int width,int height) {
        return new LinearLayout.LayoutParams(width>0?d(width):width,height>0?d(height):height);
    }
    LinearLayout.LayoutParams grow() { return new LinearLayout.LayoutParams(0,WRAP,1); }
    void gap(LinearLayout parent,int size) { parent.addView(new Space(a),lp(size,size)); }
    void pad(View v, int h, int y) { v.setPadding(d(h),d(y),d(h),d(y)); }
    TextView text(String value,float size,int color,boolean strong) {
        TextView v=new TextView(a);
        v.setText(value);
        v.setTextColor(color);
        v.setTextSize(size);
        v.setIncludeFontPadding(false);
        v.setTypeface(Typeface.create(strong?"sans-serif-medium":"sans-serif",Typeface.NORMAL));
        v.setLineSpacing(0,1.08f);
        return v;
    }
    GradientDrawable surface(int color,int radius) {
        GradientDrawable b=new GradientDrawable();
        b.setColor(color);
        b.setCornerRadius(d(radius));
        return b;
    }
    void action(View v, int color,int radius,View.OnClickListener click) {
        v.setBackground(new RippleDrawable(ColorStateList.valueOf(a.getColor(R.color.ripple)),surface(color,radius),surface(WHITE,radius)));
        v.setOnClickListener(click);
        v.setFocusable(true);
    }
    ImageView icon(String path,int color,int size) {
        ImageView image=new ImageView(a);
        int px=d(size);
        Bitmap bitmap=Bitmap.createBitmap(px,px, Bitmap.Config.ARGB_8888);
        Canvas canvas=new Canvas(bitmap);
        canvas.scale(px/24f,px/24f);
        Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(color);
        p.setStrokeWidth(1.85f);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
        canvas.drawPath(PathParser.createPathFromPathData(path),p);
        image.setImageBitmap(bitmap);
        image.setScaleType(ImageView.ScaleType.CENTER);
        return image;
    }
    View button(String label,String path,boolean primary,View.OnClickListener listener) {
        LinearLayout b=row();
        b.setGravity(Gravity.CENTER);
        pad(b,14,13);
        b.setMinimumHeight(d(50));
        TextView name=text(label,15,primary?INK:WHITE,true);
        if(primary) b.addView(name);
        if(primary) gap(b,8);
        b.addView(icon(path,primary?INK:ACCENT,20),lp(21,21));
        if(!primary) { gap(b,9); b.addView(name); }
        action(b,primary?ACCENT:PANEL,primary?30:16,listener);
        b.setContentDescription(label);
        b.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override public void onInitializeAccessibilityNodeInfo(View host,android.view.accessibility.AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host,info);
                info.setClassName(Button.class.getName());
            }
        });
        return b;
    }
    ImageView tool(String label,String path,View.OnClickListener listener) {
        ImageView b=icon(path,WHITE,23);
        b.setContentDescription(label);
        action(b,Color.TRANSPARENT,30,listener);
        b.setMinimumWidth(d(48));
        b.setMinimumHeight(d(48));
        return b;
    }
    Switch toggle() {
        Switch toggle=new Switch(a) {
            final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
            @Override protected void onDraw(Canvas canvas) {
                float center=getHeight()/2f;
                float mid=getWidth()/2f;
                float radius=d(13);
                paint.setColor(isChecked()?ACCENT:0xff4a6b8a);
                canvas.drawRoundRect(mid-d(22),center-radius,mid+d(22),center+radius,radius,radius,paint);
                paint.setColor(isChecked()?INK:0xffe1f0ff);
                boolean right=isChecked()!=(getLayoutDirection()==View.LAYOUT_DIRECTION_RTL);
                canvas.drawCircle(mid+(right?1:-1)*d(9),center,d(10),paint);
            }
        };
        return toggle;
    }
    LinearLayout screen() {
        ScrollView scroll=new ScrollView(a);
        scroll.setBackgroundColor(BG);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setClipToPadding(false);
        LinearLayout content=column();
        content.setGravity(Gravity.TOP);
        int margin=Math.max(d(20),(a.getResources().getDisplayMetrics().widthPixels-d(540))/2);
        content.setPadding(margin,d(13),margin,d(30));
        scroll.addView(content,new FrameLayout.LayoutParams(MATCH,WRAP));
        ViewCompat.setOnApplyWindowInsetsListener(scroll,(view,insets)->{
            androidx.core.graphics.Insets bars=insets.getInsets(WindowInsetsCompat.Type.systemBars()|WindowInsetsCompat.Type.displayCutout());
            view.setPadding(bars.left,bars.top,bars.right,bars.bottom);
            return insets;
        });
        a.setContentView(scroll);
        return content;
    }
    AlertDialog show(AlertDialog.Builder builder) {
        AlertDialog dialog=builder.create();
        dialog.getWindow().setBackgroundDrawable(new InsetDrawable(surface(PANEL,24),d(16)));
        dialog.show();
        return dialog;
    }
    void info(String title,String message) {
        show(new AlertDialog.Builder(a).setTitle(title).setMessage(message).setPositiveButton("Got it",null));
    }
    void toast(String text) { Toast.makeText(a,text,Toast.LENGTH_LONG).show(); }

    static final String PLAY="M6 4L20 12L6 20Z";
    static final String GEAR="M10 2H14L15 4.5L17 5.6L19.5 5.3L21.5 8.7L20 10.8V13.2L21.5 15.3L19.5 18.7L17 18.4L15 19.5L14 22H10L9 19.5L7 18.4L4.5 18.7L2.5 15.3L4 13.2V10.8L2.5 8.7L4.5 5.3L7 5.6L9 4.5ZM15.5 12A3.5 3.5 0 1 1 8.5 12A3.5 3.5 0 1 1 15.5 12";
    static final String DOWNLOAD="M12 3V15M7 10L12 15L17 10M4 15V19Q4 21 6 21H18Q20 21 20 19V15";
    static final String FILE="M2 7V6Q2 4 4 4H9L12 7H20Q22 7 22 9V18Q22 20 20 20H4Q2 20 2 18ZM2 10H22";
    static final String LINK="M9.5 14.5L14.5 9.5M10 7L13 4A5 5 0 0 1 20 11L17 14M14 17L11 20A5 5 0 0 1 4 13L7 10";
    static final String PIP="M4 18H3Q2 18 2 17V5Q2 4 3 4H20Q21 4 21 5V8M12 12H22V20H12ZM5 7L9 11M5 11H9V7";
    static final String MOON="M20.8 14A9 9 0 0 1 10 3.2A8 8 0 0 0 20.8 14ZM17 2V8M14 5H20";
    static final String CALL="M4 3Q2 3 2.5 6Q5 19 18 21.5Q21 22 21 20V16L16 14L14 16Q9 14 8 10L10 8L8 3ZM15 3Q20 4 21 9M15 7L17 9";
    static final String BACK="M20 12H4M11 5L4 12L11 19";
    static final String EXPAND="M3 9V4H8M16 4H21V9M3 15V20H8M16 20H21V15";
    static final String EXIT="M8 4V9H3M21 9H16V4M3 15H8V20M21 15H16V20";
    static final String OUT="M5 19L18 6M6 6H18V18";
    static final String INFO="M22 12A10 10 0 1 1 2 12A10 10 0 1 1 22 12M12 11V17M12 7V7.4";
    static final String RIGHT="M9 6L15 12L9 18";
}
